package com.example.data

import com.example.ui.theme.NoteColorPalette
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class NoteRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("يجب تسجيل الدخول بحساب Google قبل الوصول إلى الملاحظات.")
        }
        return uid
    }

    private fun requireValidNoteId(noteId: String) {
        require(noteId.matches(Regex("^[a-zA-Z0-9_\\-]{1,128}$"))) {
            "معرّف الملاحظة غير صالح."
        }
    }

    private fun notesCollection(userId: String) =
        db.collection("users").document(userId).collection("notes")

    fun observeNotes(userId: String): Flow<List<NoteItem>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank." }
        val path = "users/$userId/notes"
        emitAll(
            notesCollection(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        NoteItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedWith(
                        compareByDescending<NoteItem> { it.alarmTriggered }
                            .thenByDescending { it.pinned }
                            .thenByDescending { it.updatedAt?.toDate()?.time ?: 0L },
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    suspend fun createNote(
        userId: String,
        title: String,
        content: String,
        colorHex: String,
        recurrence: RecurrenceType,
        reminderEnabled: Boolean,
        reminderAtMillis: Long,
        pinned: Boolean = false,
    ): Result<NoteItem> {
        var docPath = "users/$userId/notes"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل؛ تعذر الحفظ." }
            val sanitizedTitle = title.trim().take(NoteSchedulingHelper.MAX_TITLE_LENGTH)
            require(content.length <= NoteSchedulingHelper.MAX_CONTENT_LENGTH) {
                "النص تجاوز الحد الأقصى المسموح للتخزين السحابي."
            }
            val safeColor = if (NoteColorPalette.isValidHex(colorHex)) {
                colorHex.uppercase()
            } else {
                NoteColorPalette.DEFAULT_HEX
            }
            val safeReminderMillis = if (reminderEnabled) reminderAtMillis.coerceAtLeast(0L) else 0L

            val docRef = notesCollection(uid).document()
            docPath = docRef.path
            val notifId = NoteSchedulingHelper.stableNotificationId(docRef.id)

            // Never include "id" in the map because @DocumentId populates it on read
            val payload = mapOf(
                "userId" to uid,
                "title" to sanitizedTitle,
                "content" to content,
                "colorHex" to safeColor,
                "recurrence" to recurrence.name,
                "reminderEnabled" to reminderEnabled,
                "reminderAtMillis" to safeReminderMillis,
                "alarmTriggered" to false,
                "pinned" to pinned,
                "notificationId" to notifId,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(
                NoteItem(
                    id = docRef.id,
                    userId = uid,
                    title = sanitizedTitle,
                    content = content,
                    colorHex = safeColor,
                    recurrence = recurrence.name,
                    reminderEnabled = reminderEnabled,
                    reminderAtMillis = safeReminderMillis,
                    alarmTriggered = false,
                    pinned = pinned,
                    notificationId = notifId,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNote(
        userId: String,
        noteId: String,
        title: String,
        content: String,
        colorHex: String,
        recurrence: RecurrenceType,
        reminderEnabled: Boolean,
        reminderAtMillis: Long,
        alarmTriggered: Boolean,
        pinned: Boolean,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل؛ تعذر التحديث." }
            requireValidNoteId(noteId)
            val sanitizedTitle = title.trim().take(NoteSchedulingHelper.MAX_TITLE_LENGTH)
            require(content.length <= NoteSchedulingHelper.MAX_CONTENT_LENGTH) {
                "النص تجاوز الحد الأقصى المسموح للتخزين السحابي."
            }
            val safeColor = if (NoteColorPalette.isValidHex(colorHex)) {
                colorHex.uppercase()
            } else {
                NoteColorPalette.DEFAULT_HEX
            }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "title" to sanitizedTitle,
                    "content" to content,
                    "colorHex" to safeColor,
                    "recurrence" to recurrence.name,
                    "reminderEnabled" to reminderEnabled,
                    "reminderAtMillis" to reminderAtMillis.coerceAtLeast(0L),
                    "alarmTriggered" to alarmTriggered,
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAlarmState(
        userId: String,
        noteId: String,
        reminderEnabled: Boolean,
        reminderAtMillis: Long,
        alarmTriggered: Boolean,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل." }
            requireValidNoteId(noteId)
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "reminderEnabled" to reminderEnabled,
                    "reminderAtMillis" to reminderAtMillis.coerceAtLeast(0L),
                    "alarmTriggered" to alarmTriggered,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePin(userId: String, noteId: String, pinned: Boolean): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل." }
            requireValidNoteId(noteId)
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateColor(userId: String, noteId: String, colorHex: String): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل." }
            requireValidNoteId(noteId)
            val safeColor = if (NoteColorPalette.isValidHex(colorHex)) {
                colorHex.uppercase()
            } else {
                NoteColorPalette.DEFAULT_HEX
            }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "colorHex" to safeColor,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "تغيّر الحساب المسجّل." }
            requireValidNoteId(noteId)
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
