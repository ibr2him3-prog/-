package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.NoteFilter
import com.example.data.NoteItem
import com.example.data.NoteRepository
import com.example.data.NoteSchedulingHelper
import com.example.data.RecurrenceType
import com.example.data.UiState
import com.example.notifications.AlarmEvents
import com.example.notifications.LocalAlarmStore
import com.example.notifications.NotificationHelper
import com.example.notifications.ReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EditorDraft(
    val noteId: String? = null,
    val title: String = "",
    val content: String = "",
    val colorHex: String = "#FAF7F2",
    val recurrence: RecurrenceType = RecurrenceType.NONE,
    val reminderEnabled: Boolean = false,
    val reminderAtMillis: Long = NoteSchedulingHelper.defaultUpcomingReminderMillis(),
    val alarmTriggered: Boolean = false,
    val pinned: Boolean = false,
    val notificationId: Int = 1,
)

class NotesViewModel(
    private val repository: NoteRepository,
    private val currentUserId: String,
    private val appContext: Context,
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(NoteFilter.ALL)
    val activeFilter: StateFlow<NoteFilter> = _activeFilter.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    // Two-tier Flow error handling unwrapping CancellationException down to FirebaseFirestoreException
    val notesState: StateFlow<UiState<List<NoteItem>>> = repository.observeNotes(currentUserId)
        .map<List<NoteItem>, UiState<List<NoteItem>>> { notes ->
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                reconcileLocalAlarms(notes)
            }
            UiState.Success(notes)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.localizedMessage ?: "تعذر تحميل الملاحظات"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = UiState.Loading,
        )

    val filteredNotes: StateFlow<List<NoteItem>> = combine(
        notesState,
        _searchQuery,
        _activeFilter,
    ) { state, query, filter ->
        val list = (state as? UiState.Success)?.data ?: return@combine emptyList()
        val trimmed = query.trim().lowercase()
        list.filter { note ->
            val matchesFilter = when (filter) {
                NoteFilter.ALL -> true
                NoteFilter.DAILY -> note.recurrenceType == RecurrenceType.DAILY
                NoteFilter.WEEKLY -> note.recurrenceType == RecurrenceType.WEEKLY
                NoteFilter.MONTHLY -> note.recurrenceType == RecurrenceType.MONTHLY
                NoteFilter.WITH_REMINDER -> note.reminderEnabled || note.alarmTriggered
            }
            val matchesQuery = trimmed.isEmpty() ||
                note.title.lowercase().contains(trimmed) ||
                note.content.lowercase().contains(trimmed)
            matchesFilter && matchesQuery
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList(),
    )

    val ringingNotes: StateFlow<List<NoteItem>> = notesState
        .map { state ->
            (state as? UiState.Success)?.data?.filter { it.alarmTriggered } ?: emptyList()
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList(),
        )

    init {
        viewModelScope.launch {
            AlarmEvents.triggeredNoteIds.collect { noteId ->
                val state = notesState.value
                val target = (state as? UiState.Success)?.data?.firstOrNull { it.id == noteId }
                if (target != null && !target.alarmTriggered) {
                    repository.updateAlarmState(
                        userId = currentUserId,
                        noteId = noteId,
                        reminderEnabled = true,
                        reminderAtMillis = target.reminderAtMillis,
                        alarmTriggered = true,
                    )
                }
            }
        }
    }

    private fun reconcileLocalAlarms(notes: List<NoteItem>) {
        val localTriggeredIds = LocalAlarmStore.getTriggeredNoteIds(appContext, currentUserId)
        val activeIds = notes.map { it.id }.toSet()

        // Cancel orphaned or cross-account local alarms immediately
        LocalAlarmStore.getAll(appContext).forEach { record ->
            val belongsToOtherUser = record.ownerUid.isNotEmpty() && record.ownerUid != currentUserId
            if (belongsToOtherUser || record.noteId !in activeIds) {
                ReminderScheduler.stopAndClearNoteReminder(
                    appContext,
                    record.noteId,
                    record.notificationId,
                )
            }
        }

        for (note in notes) {
            if (note.id in localTriggeredIds && !note.alarmTriggered && note.reminderEnabled) {
                // Alarm fired locally while app was closed -> reflect triggered state in Firestore
                viewModelScope.launch {
                    repository.updateAlarmState(
                        userId = currentUserId,
                        noteId = note.id,
                        reminderEnabled = true,
                        reminderAtMillis = note.reminderAtMillis,
                        alarmTriggered = true,
                    )
                }
            } else if (note.reminderEnabled) {
                ReminderScheduler.scheduleNoteReminder(appContext, note)
            } else {
                ReminderScheduler.stopAndClearNoteReminder(
                    appContext,
                    note.id,
                    note.safeNotificationId,
                )
            }
        }
    }

    fun onSearchQueryChanged(value: String) {
        _searchQuery.value = value
    }

    fun onFilterSelected(filter: NoteFilter) {
        _activeFilter.value = filter
    }

    fun findNoteById(noteId: String?): NoteItem? {
        if (noteId.isNullOrBlank()) return null
        return (notesState.value as? UiState.Success)?.data?.firstOrNull { it.id == noteId }
    }

    suspend fun saveDraft(draft: EditorDraft, showToast: Boolean = true): Result<String> {
        val isNew = draft.noteId.isNullOrBlank()
        if (isNew && draft.title.isBlank() && draft.content.isBlank() && !draft.reminderEnabled) {
            return Result.success("")
        }
        if (draft.content.length > NoteSchedulingHelper.MAX_CONTENT_LENGTH) {
            _messages.tryEmit("النص طويل جداً ويتجاوز السعة المتاحة للملاحظة الواحدة.")
            return Result.failure(IllegalArgumentException("Content too long"))
        }

        _isSaving.value = true
        return try {
            val effectiveReminderAt = if (draft.reminderEnabled) {
                draft.reminderAtMillis.coerceAtLeast(0L)
            } else {
                0L
            }

            if (isNew) {
                val res = repository.createNote(
                    userId = currentUserId,
                    title = draft.title,
                    content = draft.content,
                    colorHex = draft.colorHex,
                    recurrence = draft.recurrence,
                    reminderEnabled = draft.reminderEnabled,
                    reminderAtMillis = effectiveReminderAt,
                    pinned = draft.pinned,
                )
                res.onSuccess { created ->
                    if (created.reminderEnabled && created.reminderAtMillis > 0L) {
                        ReminderScheduler.scheduleNoteReminder(appContext, created)
                    }
                    if (showToast) _messages.tryEmit("تم حفظ الملاحظة")
                }.onFailure {
                    _messages.tryEmit("تعذر حفظ الملاحظة. تحقق من الاتصال.")
                }
                res.map { it.id }
            } else {
                val noteId = draft.noteId!!
                val stillTriggered = draft.alarmTriggered && draft.reminderEnabled
                val res = repository.updateNote(
                    userId = currentUserId,
                    noteId = noteId,
                    title = draft.title,
                    content = draft.content,
                    colorHex = draft.colorHex,
                    recurrence = draft.recurrence,
                    reminderEnabled = draft.reminderEnabled,
                    reminderAtMillis = effectiveReminderAt,
                    alarmTriggered = stillTriggered,
                    pinned = draft.pinned,
                )
                res.onSuccess {
                    val updatedNote = NoteItem(
                        id = noteId,
                        userId = currentUserId,
                        title = draft.title,
                        content = draft.content,
                        colorHex = draft.colorHex,
                        recurrence = draft.recurrence.name,
                        reminderEnabled = draft.reminderEnabled,
                        reminderAtMillis = effectiveReminderAt,
                        alarmTriggered = stillTriggered,
                        pinned = draft.pinned,
                        notificationId = draft.notificationId.toLong().coerceAtLeast(1L),
                    )
                    if (updatedNote.reminderEnabled && updatedNote.reminderAtMillis > 0L) {
                        if (!stillTriggered) {
                            NotificationHelper.cancelNotification(appContext, updatedNote.safeNotificationId)
                        }
                        ReminderScheduler.scheduleNoteReminder(appContext, updatedNote)
                    } else {
                        ReminderScheduler.stopAndClearNoteReminder(
                            appContext,
                            updatedNote.id,
                            updatedNote.safeNotificationId,
                        )
                    }
                    if (showToast) _messages.tryEmit("تم تحديث الملاحظة")
                }.onFailure {
                    _messages.tryEmit("تعذر تحديث الملاحظة. تحقق من الاتصال.")
                }
                res.map { noteId }
            }
        } finally {
            _isSaving.value = false
        }
    }

    /**
     * Stops the active reminder inside the note, clears the triggered flag,
     * cancels AlarmManager, and closes the persistent notification.
     */
    fun stopReminderAndCloseNotification(noteId: String, notificationId: Int, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            // Stop local notification IMMEDIATELY so the user feels instant relief inside the note
            ReminderScheduler.stopAndClearNoteReminder(appContext, noteId, notificationId)
            val result = repository.updateAlarmState(
                userId = currentUserId,
                noteId = noteId,
                reminderEnabled = false,
                reminderAtMillis = 0L,
                alarmTriggered = false,
            )
            result.onSuccess {
                _messages.tryEmit("تم إيقاف التذكير وإغلاق الإشعار")
                onDone()
            }.onFailure {
                _messages.tryEmit("تم إغلاق الإشعار محلياً، وتعذر تحديث المزامنة السحابية.")
                onDone()
            }
        }
    }

    /**
     * Closes the currently ringing persistent notification for a DAILY/WEEKLY/MONTHLY
     * note and automatically schedules the next future occurrence.
     */
    fun acknowledgeAndScheduleNext(
        note: NoteItem,
        onScheduled: (Long) -> Unit = {},
    ) {
        viewModelScope.launch {
            val nextMillis = NoteSchedulingHelper.computeNextOccurrence(
                baseTriggerMillis = note.reminderAtMillis,
                recurrence = note.recurrenceType,
            )
            ReminderScheduler.acknowledgeAndScheduleNext(appContext, note, nextMillis)
            val result = repository.updateAlarmState(
                userId = currentUserId,
                noteId = note.id,
                reminderEnabled = true,
                reminderAtMillis = nextMillis,
                alarmTriggered = false,
            )
            result.onSuccess {
                _messages.tryEmit("تم إغلاق الإشعار وجدولة الموعد القادم")
                onScheduled(nextMillis)
            }.onFailure {
                _messages.tryEmit("تم إغلاق الإشعار، وتعذر حفظ الموعد القادم سحابياً.")
            }
        }
    }

    fun togglePin(note: NoteItem) {
        viewModelScope.launch {
            repository.togglePin(currentUserId, note.id, !note.pinned)
                .onFailure { _messages.tryEmit("تعذر تغيير حالة التثبيت.") }
        }
    }

    fun quickChangeColor(note: NoteItem, hex: String) {
        viewModelScope.launch {
            repository.updateColor(currentUserId, note.id, hex)
                .onSuccess {
                    if (note.reminderEnabled) {
                        ReminderScheduler.scheduleNoteReminder(appContext, note.copy(colorHex = hex))
                    }
                }
                .onFailure { _messages.tryEmit("تعذر تغيير لون الملاحظة.") }
        }
    }

    fun deleteNote(note: NoteItem, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            ReminderScheduler.stopAndClearNoteReminder(appContext, note.id, note.safeNotificationId)
            repository.deleteNote(currentUserId, note.id)
                .onSuccess {
                    _messages.tryEmit("تم حذف الملاحظة وإيقاف تذكيرها")
                    onDeleted()
                }
                .onFailure {
                    _messages.tryEmit("تعذر حذف الملاحظة.")
                }
        }
    }

    fun cleanupLocalAlarmsOnSignOut() {
        LocalAlarmStore.getAll(appContext).forEach { record ->
            ReminderScheduler.cancelNoteAlarm(appContext, record.noteId, record.notificationId)
        }
        LocalAlarmStore.clearAll(appContext)
    }
}
