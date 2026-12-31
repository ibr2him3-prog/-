package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.data.NoteRepository
import com.example.data.UiState
import com.example.notifications.LocalAlarmStore
import com.example.notifications.NotificationHelper
import com.example.notifications.ReminderScheduler
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.HomeNotesScreen
import com.example.ui.screens.NoteEditorScreen
import com.example.ui.screens.ScheduleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.NabbihniTheme
import com.example.ui.viewmodel.NotesViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ROUTE_NOTES = "notes"
private const val ROUTE_SCHEDULE = "schedule"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_EDITOR_BASE = "editor"
private const val ARG_NOTE_ID = "noteId"
private const val NEW_NOTE_TOKEN = "__new__"
private const val ROUTE_EDITOR = "$ROUTE_EDITOR_BASE/{$ARG_NOTE_ID}"

class MainActivity : ComponentActivity() {
    private val deepLinkNoteId = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        lifecycleScope.launch(Dispatchers.IO) {
            NotificationHelper.ensureChannel(applicationContext)
        }

        setContent {
            NabbihniTheme {
                val pendingNoteId by deepLinkNoteId.asStateFlow().collectAsStateWithLifecycle()
                NabbihniRoot(
                    pendingDeepLinkNoteId = pendingNoteId,
                    onConsumeDeepLink = { deepLinkNoteId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val noteId = intent?.getStringExtra(NotificationHelper.EXTRA_NOTE_ID)
        intent?.removeExtra(NotificationHelper.EXTRA_NOTE_ID)
        if (LocalAlarmStore.isSafeId(noteId)) {
            deepLinkNoteId.value = noteId
        }
    }
}

@Composable
private fun NabbihniRoot(
    pendingDeepLinkNoteId: String?,
    onConsumeDeepLink: () -> Unit,
) {
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { })
    } else {
        key(user.uid) {
            AuthenticatedNabbihniApp(
                currentUser = user,
                pendingDeepLinkNoteId = pendingDeepLinkNoteId,
                onConsumeDeepLink = onConsumeDeepLink,
            )
        }
    }
}

@Composable
private fun AuthenticatedNabbihniApp(
    currentUser: FirebaseUser,
    pendingDeepLinkNoteId: String?,
    onConsumeDeepLink: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: NotesViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                NotesViewModel(
                    repository = NoteRepository(db),
                    currentUserId = currentUser.uid,
                    appContext = app.applicationContext,
                )
            }
        },
    )

    val notesState by viewModel.notesState.collectAsStateWithLifecycle()
    val filteredNotes by viewModel.filteredNotes.collectAsStateWithLifecycle()
    val ringingNotes by viewModel.ringingNotes.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by viewModel.activeFilter.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()

    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    var canExactAlarm by remember {
        mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context))
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted || NotificationHelper.hasNotificationPermission(context)
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
        }
    }

    // Refresh permission statuses whenever returning from system settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
                canExactAlarm = ReminderScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Snackbar feedback stream
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // Deep-link only to a verified note owned by the currently signed-in user
    LaunchedEffect(pendingDeepLinkNoteId, notesState) {
        val requestedId = pendingDeepLinkNoteId
        if (!requestedId.isNullOrBlank() && notesState is UiState.Success) {
            val ownsNote = (notesState as UiState.Success<List<com.example.data.NoteItem>>)
                .data.any { it.id == requestedId }
            if (ownsNote && LocalAlarmStore.isSafeId(requestedId)) {
                navController.navigate("$ROUTE_EDITOR_BASE/$requestedId") {
                    launchSingleTop = true
                }
            }
            onConsumeDeepLink()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showTopLevelChrome = currentRoute in listOf(ROUTE_NOTES, ROUTE_SCHEDULE, ROUTE_SETTINGS)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp

        val openNote: (String) -> Unit = { id ->
            navController.navigate("$ROUTE_EDITOR_BASE/$id") { launchSingleTop = true }
        }
        val openNewNote: () -> Unit = {
            navController.navigate("$ROUTE_EDITOR_BASE/$NEW_NOTE_TOKEN") { launchSingleTop = true }
        }

        val navContent: @Composable () -> Unit = {
            NavHost(
                navController = navController,
                startDestination = ROUTE_NOTES,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(ROUTE_NOTES) {
                    HomeNotesScreen(
                        notesState = notesState,
                        filteredNotes = filteredNotes,
                        ringingNotes = ringingNotes,
                        searchQuery = searchQuery,
                        activeFilter = activeFilter,
                        hasNotificationPermission = hasNotifPermission,
                        isWideLayout = isWide,
                        onRequestNotificationPermission = ::requestNotificationPermission,
                        onSearchQueryChanged = viewModel::onSearchQueryChanged,
                        onFilterSelected = viewModel::onFilterSelected,
                        onOpenNote = openNote,
                        onTogglePin = viewModel::togglePin,
                        onQuickChangeColor = viewModel::quickChangeColor,
                    )
                }

                composable(ROUTE_SCHEDULE) {
                    ScheduleScreen(
                        notesState = notesState,
                        onOpenNote = openNote,
                    )
                }

                composable(ROUTE_SETTINGS) {
                    SettingsScreen(
                        currentUser = currentUser,
                        notesState = notesState,
                        hasNotificationPermission = hasNotifPermission,
                        canScheduleExactAlarms = canExactAlarm,
                        onRequestNotificationPermission = ::requestNotificationPermission,
                        onSignOut = {
                            viewModel.cleanupLocalAlarmsOnSignOut()
                            signOutUser(credentialManager, scope)
                        },
                    )
                }

                composable(
                    route = ROUTE_EDITOR,
                    arguments = listOf(navArgument(ARG_NOTE_ID) { type = NavType.StringType }),
                ) { entry ->
                    val rawId = entry.arguments?.getString(ARG_NOTE_ID)
                    val targetNote = if (rawId.isNullOrBlank() || rawId == NEW_NOTE_TOKEN) {
                        null
                    } else {
                        (notesState as? UiState.Success)?.data?.firstOrNull { it.id == rawId }
                    }
                    NoteEditorScreen(
                        existingNote = targetNote,
                        isSaving = isSaving,
                        hasNotificationPermission = hasNotifPermission,
                        onRequestNotificationPermission = ::requestNotificationPermission,
                        onSaveDraft = viewModel::saveDraft,
                        onStopReminderAndCloseNotification = viewModel::stopReminderAndCloseNotification,
                        onAcknowledgeAndScheduleNext = viewModel::acknowledgeAndScheduleNext,
                        onDeleteNote = viewModel::deleteNote,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }

        if (isWide && showTopLevelChrome) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    NavigationRailItem(
                        selected = currentRoute == ROUTE_NOTES,
                        onClick = {
                            navController.navigate(ROUTE_NOTES) {
                                popUpTo(ROUTE_NOTES) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (currentRoute == ROUTE_NOTES) Icons.Filled.Description else Icons.Outlined.Description,
                                contentDescription = stringResource(R.string.nav_notes),
                            )
                        },
                        label = { Text(stringResource(R.string.nav_notes)) },
                        modifier = Modifier.testTag("rail_notes"),
                    )
                    NavigationRailItem(
                        selected = currentRoute == ROUTE_SCHEDULE,
                        onClick = {
                            navController.navigate(ROUTE_SCHEDULE) {
                                popUpTo(ROUTE_NOTES) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (ringingNotes.isNotEmpty()) {
                                        Badge { Text("${ringingNotes.size}") }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (currentRoute == ROUTE_SCHEDULE) Icons.Filled.Alarm else Icons.Outlined.Alarm,
                                    contentDescription = stringResource(R.string.nav_schedule),
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.nav_schedule)) },
                        modifier = Modifier.testTag("rail_schedule"),
                    )
                    NavigationRailItem(
                        selected = currentRoute == ROUTE_SETTINGS,
                        onClick = {
                            navController.navigate(ROUTE_SETTINGS) {
                                popUpTo(ROUTE_NOTES) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = if (currentRoute == ROUTE_SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.nav_settings),
                            )
                        },
                        label = { Text(stringResource(R.string.nav_settings)) },
                        modifier = Modifier.testTag("rail_settings"),
                    )
                }

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    floatingActionButton = {
                        if (currentRoute == ROUTE_NOTES || currentRoute == ROUTE_SCHEDULE) {
                            ExtendedFloatingActionButton(
                                onClick = openNewNote,
                                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                                text = { Text(stringResource(R.string.fab_new_note)) },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.testTag("fab_new_note"),
                            )
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        navContent()
                    }
                }
            }
        } else {
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showTopLevelChrome) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationBarItem(
                                selected = currentRoute == ROUTE_NOTES,
                                onClick = {
                                    navController.navigate(ROUTE_NOTES) {
                                        popUpTo(ROUTE_NOTES) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_NOTES) Icons.Filled.Description else Icons.Outlined.Description,
                                        contentDescription = stringResource(R.string.nav_notes),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_notes)) },
                                modifier = Modifier.testTag("nav_notes"),
                            )
                            NavigationBarItem(
                                selected = currentRoute == ROUTE_SCHEDULE,
                                onClick = {
                                    navController.navigate(ROUTE_SCHEDULE) {
                                        popUpTo(ROUTE_NOTES) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (ringingNotes.isNotEmpty()) {
                                                Badge { Text("${ringingNotes.size}") }
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (currentRoute == ROUTE_SCHEDULE) Icons.Filled.Alarm else Icons.Outlined.Alarm,
                                            contentDescription = stringResource(R.string.nav_schedule),
                                        )
                                    }
                                },
                                label = { Text(stringResource(R.string.nav_schedule)) },
                                modifier = Modifier.testTag("nav_schedule"),
                            )
                            NavigationBarItem(
                                selected = currentRoute == ROUTE_SETTINGS,
                                onClick = {
                                    navController.navigate(ROUTE_SETTINGS) {
                                        popUpTo(ROUTE_NOTES) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (currentRoute == ROUTE_SETTINGS) Icons.Filled.Settings else Icons.Outlined.Settings,
                                        contentDescription = stringResource(R.string.nav_settings),
                                    )
                                },
                                label = { Text(stringResource(R.string.nav_settings)) },
                                modifier = Modifier.testTag("nav_settings"),
                            )
                        }
                    }
                },
                floatingActionButton = {
                    if (currentRoute == ROUTE_NOTES || currentRoute == ROUTE_SCHEDULE) {
                        ExtendedFloatingActionButton(
                            onClick = openNewNote,
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            text = { Text(stringResource(R.string.fab_new_note)) },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.testTag("fab_new_note"),
                        )
                    }
                },
            ) { innerPadding ->
                val paddingModifier = if (showTopLevelChrome) {
                    Modifier.padding(innerPadding)
                } else {
                    Modifier
                }
                Box(modifier = paddingModifier.fillMaxSize()) {
                    navContent()
                }
            }
        }
    }
}
