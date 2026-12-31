package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.NoteItem
import com.example.data.RecurrenceType
import com.example.data.UiState
import com.example.ui.theme.NoteColorPalette
import com.example.util.ArabicDateFormatter

@Composable
fun ScheduleScreen(
    notesState: UiState<List<NoteItem>>,
    onOpenNote: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val allNotes = (notesState as? UiState.Success)?.data ?: emptyList()

    val ringing = remember(allNotes) {
        allNotes.filter { it.alarmTriggered }.sortedBy { it.reminderAtMillis }
    }
    val daily = remember(allNotes) {
        allNotes.filter { !it.alarmTriggered && it.reminderEnabled && it.recurrenceType == RecurrenceType.DAILY }
            .sortedBy { it.reminderAtMillis }
    }
    val weekly = remember(allNotes) {
        allNotes.filter { !it.alarmTriggered && it.reminderEnabled && it.recurrenceType == RecurrenceType.WEEKLY }
            .sortedBy { it.reminderAtMillis }
    }
    val monthly = remember(allNotes) {
        allNotes.filter { !it.alarmTriggered && it.reminderEnabled && it.recurrenceType == RecurrenceType.MONTHLY }
            .sortedBy { it.reminderAtMillis }
    }
    val once = remember(allNotes) {
        allNotes.filter { !it.alarmTriggered && it.reminderEnabled && it.recurrenceType == RecurrenceType.NONE }
            .sortedBy { it.reminderAtMillis }
    }

    val hasAny = ringing.isNotEmpty() || daily.isNotEmpty() || weekly.isNotEmpty() ||
        monthly.isNotEmpty() || once.isNotEmpty()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .testTag("schedule_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.nav_schedule),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "كل مهامك وتذكيراتك اليومية والأسبوعية والشهرية في مكان واحد",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!hasAny) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 72.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.EventAvailable,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.empty_schedule_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.empty_schedule_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                if (ringing.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = "تنبيهات نشطة الآن (${ringing.size})",
                            isUrgent = true,
                        )
                    }
                    items(ringing, key = { "ring_${it.id}" }) { note ->
                        ScheduleNoteRow(note = note, onClick = { onOpenNote(note.id) })
                    }
                }

                if (daily.isNotEmpty()) {
                    item { SectionHeader(title = "مهام يومية (${daily.size})", isUrgent = false) }
                    items(daily, key = { "day_${it.id}" }) { note ->
                        ScheduleNoteRow(note = note, onClick = { onOpenNote(note.id) })
                    }
                }

                if (weekly.isNotEmpty()) {
                    item { SectionHeader(title = "مهام أسبوعية (${weekly.size})", isUrgent = false) }
                    items(weekly, key = { "week_${it.id}" }) { note ->
                        ScheduleNoteRow(note = note, onClick = { onOpenNote(note.id) })
                    }
                }

                if (monthly.isNotEmpty()) {
                    item { SectionHeader(title = "مهام شهرية (${monthly.size})", isUrgent = false) }
                    items(monthly, key = { "month_${it.id}" }) { note ->
                        ScheduleNoteRow(note = note, onClick = { onOpenNote(note.id) })
                    }
                }

                if (once.isNotEmpty()) {
                    item { SectionHeader(title = "تذكيرات مرة واحدة (${once.size})", isUrgent = false) }
                    items(once, key = { "once_${it.id}" }) { note ->
                        ScheduleNoteRow(note = note, onClick = { onOpenNote(note.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, isUrgent: Boolean) {
    Row(
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (isUrgent) Icons.Filled.NotificationsActive else Icons.Outlined.Repeat,
            contentDescription = null,
            tint = if (isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = if (isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun ScheduleNoteRow(
    note: NoteItem,
    onClick: () -> Unit,
) {
    val bgColor = NoteColorPalette.parseColor(note.colorHex)
    val contentColor = NoteColorPalette.contentColorFor(bgColor)
    val secondaryColor = NoteColorPalette.secondaryContentColorFor(bgColor)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        border = BorderStroke(
            width = if (note.alarmTriggered) 2.dp else 1.dp,
            color = if (note.alarmTriggered) {
                MaterialTheme.colorScheme.error
            } else {
                NoteColorPalette.borderColorFor(bgColor)
            },
        ),
        shadowElevation = if (note.alarmTriggered) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("schedule_note_${note.id}")
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(
                        if (note.alarmTriggered) {
                            MaterialTheme.colorScheme.error
                        } else {
                            NoteColorPalette.subtleOverlayFor(bgColor)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (note.alarmTriggered) {
                        Icons.Filled.NotificationsActive
                    } else {
                        Icons.Filled.AlarmOn
                    },
                    contentDescription = null,
                    tint = if (note.alarmTriggered) {
                        MaterialTheme.colorScheme.onError
                    } else {
                        contentColor
                    },
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = note.displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (note.alarmTriggered) {
                        "يرن الآن — اضغط لفتح الملاحظة وإيقافه"
                    } else {
                        "${ArabicDateFormatter.formatDate(note.reminderAtMillis)} • ${ArabicDateFormatter.formatTime(note.reminderAtMillis)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (note.alarmTriggered) MaterialTheme.colorScheme.error else secondaryColor,
                    fontWeight = if (note.alarmTriggered) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (!note.alarmTriggered && note.reminderAtMillis > 0L) {
                    Text(
                        text = ArabicDateFormatter.formatRelativeCountdown(note.reminderAtMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor,
                    )
                }
            }
        }
    }
}
