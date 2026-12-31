package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.NoteItem
import com.example.data.NoteSchedulingHelper
import com.example.data.RecurrenceType
import com.example.ui.components.ColorPickerDialog
import com.example.ui.components.ReminderDatePickerDialog
import com.example.ui.components.ReminderTimePickerDialog
import com.example.ui.theme.NoteColorPalette
import com.example.ui.viewmodel.EditorDraft
import com.example.util.ArabicDateFormatter
import java.util.Calendar
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    existingNote: NoteItem?,
    isSaving: Boolean,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onSaveDraft: suspend (EditorDraft, Boolean) -> Result<String>,
    onStopReminderAndCloseNotification: (noteId: String, notificationId: Int, onDone: () -> Unit) -> Unit,
    onAcknowledgeAndScheduleNext: (note: NoteItem, onScheduled: (Long) -> Unit) -> Unit,
    onDeleteNote: (NoteItem, () -> Unit) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    var currentNoteId by remember(existingNote?.id) { mutableStateOf(existingNote?.id) }
    var title by remember(existingNote?.id) { mutableStateOf(existingNote?.title ?: "") }
    var content by remember(existingNote?.id) { mutableStateOf(existingNote?.content ?: "") }
    var colorHex by remember(existingNote?.id) {
        mutableStateOf(existingNote?.colorHex ?: NoteColorPalette.DEFAULT_HEX)
    }
    var recurrence by remember(existingNote?.id) {
        mutableStateOf(existingNote?.recurrenceType ?: RecurrenceType.NONE)
    }
    var reminderEnabled by remember(existingNote?.id) {
        mutableStateOf(existingNote?.reminderEnabled ?: false)
    }
    var reminderAtMillis by remember(existingNote?.id) {
        mutableStateOf(
            if ((existingNote?.reminderAtMillis ?: 0L) > 0L) {
                existingNote!!.reminderAtMillis
            } else {
                NoteSchedulingHelper.defaultUpcomingReminderMillis()
            },
        )
    }
    // Sync alarmTriggered live if it fires while the user has the note open!
    var alarmTriggeredLocal by remember(existingNote?.id, existingNote?.alarmTriggered) {
        mutableStateOf(existingNote?.alarmTriggered ?: false)
    }
    var pinned by remember(existingNote?.id) { mutableStateOf(existingNote?.pinned ?: false) }

    var showColorDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val animatedBg by animateColorAsState(
        targetValue = NoteColorPalette.parseColor(colorHex),
        animationSpec = tween(260),
        label = "editor_bg",
    )
    val inkColor = NoteColorPalette.contentColorFor(animatedBg)
    val secondaryInk = NoteColorPalette.secondaryContentColorFor(animatedBg)
    val overlayColor = NoteColorPalette.subtleOverlayFor(animatedBg)
    val borderColor = NoteColorPalette.borderColorFor(animatedBg)

    fun buildDraft() = EditorDraft(
        noteId = currentNoteId,
        title = title,
        content = content,
        colorHex = colorHex,
        recurrence = recurrence,
        reminderEnabled = reminderEnabled,
        reminderAtMillis = reminderAtMillis,
        alarmTriggered = alarmTriggeredLocal,
        pinned = pinned,
        notificationId = existingNote?.safeNotificationId ?: 1,
    )

    fun saveAndExit() {
        scope.launch {
            onSaveDraft(buildDraft(), false)
            onBack()
        }
    }

    BackHandler {
        saveAndExit()
    }

    if (showColorDialog) {
        ColorPickerDialog(
            initialHex = colorHex,
            onColorSelected = { colorHex = it },
            onDismiss = { showColorDialog = false },
        )
    }

    if (showDatePicker) {
        ReminderDatePickerDialog(
            currentMillis = reminderAtMillis,
            onDateSelected = { year, monthZero, day ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = reminderAtMillis
                    set(Calendar.YEAR, year)
                    set(Calendar.MONTH, monthZero)
                    set(Calendar.DAY_OF_MONTH, day)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                reminderAtMillis = cal.timeInMillis
            },
            onDismiss = { showDatePicker = false },
        )
    }

    if (showTimePicker) {
        ReminderTimePickerDialog(
            currentMillis = reminderAtMillis,
            onTimeSelected = { hour24, minute ->
                val cal = Calendar.getInstance().apply {
                    timeInMillis = reminderAtMillis
                    set(Calendar.HOUR_OF_DAY, hour24)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                reminderAtMillis = cal.timeInMillis
            },
            onDismiss = { showTimePicker = false },
        )
    }

    if (showDeleteConfirm && existingNote != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.note_delete_confirm_title)) },
            text = { Text(stringResource(R.string.note_delete_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteNote(existingNote) { onBack() }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_delete_note_button"),
                ) {
                    Text(stringResource(R.string.note_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.note_cancel))
                }
            },
        )
    }

    val wordCount = remember(content) { ArabicDateFormatter.countWords(content) }
    val charCount = content.length
    val isPastReminder = reminderEnabled && !alarmTriggeredLocal &&
        reminderAtMillis <= System.currentTimeMillis()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(animatedBg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top Action Bar
        Row(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = { saveAndExit() },
                modifier = Modifier.testTag("editor_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.note_back),
                    tint = inkColor,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { pinned = !pinned },
                    modifier = Modifier.testTag("editor_pin_button"),
                ) {
                    Icon(
                        imageVector = if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = stringResource(
                            if (pinned) R.string.note_unpin else R.string.note_pin,
                        ),
                        tint = inkColor,
                    )
                }
                IconButton(
                    onClick = { showColorDialog = true },
                    modifier = Modifier.testTag("editor_color_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Palette,
                        contentDescription = stringResource(R.string.cd_color_picker),
                        tint = inkColor,
                    )
                }
                if (existingNote != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("editor_delete_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_note),
                            tint = inkColor,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Button(
                    onClick = {
                        scope.launch {
                            val res = onSaveDraft(buildDraft(), true)
                            res.onSuccess { savedId ->
                                if (savedId.isNotBlank()) currentNoteId = savedId
                            }
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = inkColor,
                        contentColor = animatedBg,
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("editor_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.note_save),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        // Scrollable Note & Reminder Body
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // URGENT: Persistent ringing notification control panel (the ONLY place to dismiss it!)
            AnimatedVisibility(visible = alarmTriggeredLocal && existingNote != null) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.error),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_alarm_active_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onError,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.alarm_active_banner_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = stringResource(R.string.alarm_active_banner_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }

                        Button(
                            onClick = {
                                val target = existingNote ?: return@Button
                                onStopReminderAndCloseNotification(
                                    target.id,
                                    target.safeNotificationId,
                                ) {
                                    alarmTriggeredLocal = false
                                    reminderEnabled = false
                                    reminderAtMillis = 0L
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("stop_reminder_close_notification_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsOff,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.alarm_stop_and_close),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        if (recurrence != RecurrenceType.NONE && existingNote != null) {
                            OutlinedButton(
                                onClick = {
                                    onAcknowledgeAndScheduleNext(
                                        existingNote.copy(recurrence = recurrence.name),
                                    ) { nextMillis ->
                                        alarmTriggeredLocal = false
                                        reminderEnabled = true
                                        reminderAtMillis = nextMillis
                                    }
                                },
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("acknowledge_schedule_next_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Repeat,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.alarm_close_and_schedule_next),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }

            // Title input
            BasicTextField(
                value = title,
                onValueChange = { if (it.length <= NoteSchedulingHelper.MAX_TITLE_LENGTH) title = it },
                textStyle = MaterialTheme.typography.headlineMedium.copy(color = inkColor),
                cursorBrush = SolidColor(inkColor),
                decorationBox = { innerTextField ->
                    if (title.isEmpty()) {
                        Text(
                            text = stringResource(R.string.note_title_hint),
                            style = MaterialTheme.typography.headlineMedium,
                            color = secondaryInk.copy(alpha = 0.65f),
                        )
                    }
                    innerTextField()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_title_input"),
            )

            // Unlimited-character Note body input
            BasicTextField(
                value = content,
                onValueChange = { content = it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = inkColor),
                cursorBrush = SolidColor(inkColor),
                decorationBox = { innerTextField ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (content.isEmpty()) {
                            Text(
                                text = stringResource(R.string.note_content_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = secondaryInk.copy(alpha = 0.65f),
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .testTag("editor_content_input"),
            )

            // Live unobtrusive character & word counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "بلا حدود للأحرف • $charCount حرف • $wordCount كلمة",
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryInk,
                )
            }

            HorizontalDivider(color = borderColor)

            // Integrated Reminder & Schedule Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = overlayColor,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.reminder_section_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = inkColor,
                            )
                            Text(
                                text = stringResource(R.string.reminder_enable_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk,
                            )
                        }
                        Switch(
                            checked = reminderEnabled,
                            onCheckedChange = { enabled ->
                                reminderEnabled = enabled
                                if (enabled) {
                                    if (reminderAtMillis <= 0L) {
                                        reminderAtMillis = NoteSchedulingHelper.defaultUpcomingReminderMillis()
                                    }
                                    if (!hasNotificationPermission) {
                                        onRequestNotificationPermission()
                                    }
                                } else {
                                    alarmTriggeredLocal = false
                                    if (existingNote != null) {
                                        onStopReminderAndCloseNotification(
                                            existingNote.id,
                                            existingNote.safeNotificationId,
                                        ) {}
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("editor_reminder_switch"),
                        )
                    }

                    AnimatedVisibility(visible = reminderEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = stringResource(R.string.reminder_persistent_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk,
                            )

                            // Date & Time picker buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = animatedBg.copy(alpha = 0.85f),
                                    border = BorderStroke(1.dp, borderColor),
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .testTag("editor_pick_date_button")
                                        .clickable { showDatePicker = true },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CalendarToday,
                                            contentDescription = null,
                                            tint = inkColor,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = ArabicDateFormatter.formatDate(reminderAtMillis),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = inkColor,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = animatedBg.copy(alpha = 0.85f),
                                    border = BorderStroke(1.dp, borderColor),
                                    modifier = Modifier
                                        .weight(0.95f)
                                        .testTag("editor_pick_time_button")
                                        .clickable { showTimePicker = true },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AccessTime,
                                            contentDescription = null,
                                            tint = inkColor,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = ArabicDateFormatter.formatTime(reminderAtMillis),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = inkColor,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            if (isPastReminder) {
                                Text(
                                    text = stringResource(R.string.reminder_past_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else if (!alarmTriggeredLocal && reminderAtMillis > 0L) {
                                Text(
                                    text = ArabicDateFormatter.formatRelativeCountdown(reminderAtMillis),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = inkColor,
                                )
                            }

                            // Recurrence selector
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.reminder_recurrence_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = inkColor,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    RecurrenceType.entries.forEach { option ->
                                        FilterChip(
                                            selected = recurrence == option,
                                            onClick = { recurrence = option },
                                            label = {
                                                Text(
                                                    text = option.labelAr,
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            },
                                            shape = RoundedCornerShape(50),
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = inkColor,
                                                selectedLabelColor = animatedBg,
                                                containerColor = animatedBg.copy(alpha = 0.7f),
                                                labelColor = inkColor,
                                            ),
                                            modifier = Modifier.testTag("recurrence_chip_${option.name.lowercase()}"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        // Bottom quick color palette strip
        Surface(
            color = animatedBg,
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, borderColor),
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth(),
            ) {
                item {
                    IconButton(
                        onClick = { showColorDialog = true },
                        modifier = Modifier.testTag("editor_bottom_custom_color"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Palette,
                            contentDescription = stringResource(R.string.color_custom_button),
                            tint = inkColor,
                        )
                    }
                }
                items(NoteColorPalette.swatches) { swatch ->
                    val swatchColor = NoteColorPalette.parseColor(swatch.hex)
                    val isSelected = colorHex.equals(swatch.hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) inkColor else NoteColorPalette.borderColorFor(swatchColor),
                                shape = CircleShape,
                            )
                            .clickable { colorHex = swatch.hex },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = swatch.nameAr,
                                tint = NoteColorPalette.contentColorFor(swatchColor),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
