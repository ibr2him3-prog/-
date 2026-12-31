package com.example.notifications

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.Keep
import com.example.data.NoteItem
import com.example.data.RecurrenceType
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

@Keep
data class LocalAlarmRecord(
    val noteId: String,
    val ownerUid: String = "",
    val title: String,
    val contentPreview: String,
    val colorHex: String,
    val recurrence: String,
    val reminderEnabled: Boolean,
    val reminderAtMillis: Long,
    val alarmTriggered: Boolean,
    val notificationId: Int,
)

/**
 * Hardware-backed AES-256-GCM encrypted SharedPreferences mirror of scheduled and triggered alarms.
 * Keeps note titles and previews encrypted at rest on disk while allowing AlarmReceiver,
 * ReminderActionReceiver (swipe re-post guard), and BootCompletedReceiver to run reliably offline.
 */
object LocalAlarmStore {
    private const val PREFS_NAME = "nabbihni_secure_alarms"
    private const val KEY_ENCRYPTED_RECORDS = "alarm_records_enc"
    private const val LEGACY_PLAINTEXT_PREFS = "nabbihni_local_alarms"
    private const val LEGACY_PLAINTEXT_KEY = "alarm_records_json"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "nabbihni_alarm_store_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,128}$")

    fun isSafeId(id: String?): Boolean = !id.isNullOrBlank() && SAFE_ID_REGEX.matches(id)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "$ivB64:$ctB64"
    }

    private fun decrypt(encoded: String): String? {
        val parts = encoded.split(':')
        if (parts.size != 2) return null
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun purgeLegacyPlaintext(context: Context) {
        val legacy = context.applicationContext.getSharedPreferences(
            LEGACY_PLAINTEXT_PREFS,
            Context.MODE_PRIVATE,
        )
        if (legacy.contains(LEGACY_PLAINTEXT_KEY)) {
            legacy.edit().remove(LEGACY_PLAINTEXT_KEY).commit()
        }
    }

    @Synchronized
    fun getAll(context: Context): List<LocalAlarmRecord> {
        purgeLegacyPlaintext(context)
        val encoded = prefs(context).getString(KEY_ENCRYPTED_RECORDS, null) ?: return emptyList()
        val raw = decrypt(encoded) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val noteId = obj.optString("noteId")
                    if (!isSafeId(noteId)) continue
                    add(
                        LocalAlarmRecord(
                            noteId = noteId,
                            ownerUid = obj.optString("ownerUid", ""),
                            title = obj.optString("title"),
                            contentPreview = obj.optString("contentPreview"),
                            colorHex = obj.optString("colorHex", "#FAF7F2"),
                            recurrence = obj.optString("recurrence", RecurrenceType.NONE.name),
                            reminderEnabled = obj.optBoolean("reminderEnabled", false),
                            reminderAtMillis = obj.optLong("reminderAtMillis", 0L),
                            alarmTriggered = obj.optBoolean("alarmTriggered", false),
                            notificationId = obj.optInt("notificationId", 1).coerceAtLeast(1),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun getByNoteId(context: Context, noteId: String): LocalAlarmRecord? {
        if (!isSafeId(noteId)) return null
        return getAll(context).firstOrNull { it.noteId == noteId }
    }

    @Synchronized
    fun getTriggeredNoteIds(context: Context, ownerUid: String): Set<String> =
        getAll(context)
            .filter {
                it.reminderEnabled &&
                    it.alarmTriggered &&
                    (it.ownerUid.isEmpty() || it.ownerUid == ownerUid)
            }
            .map { it.noteId }
            .toSet()

    @Synchronized
    fun upsert(context: Context, record: LocalAlarmRecord) {
        if (!isSafeId(record.noteId)) return
        val list = getAll(context).toMutableList()
        val index = list.indexOfFirst { it.noteId == record.noteId }
        if (index >= 0) {
            list[index] = record
        } else {
            list.add(record)
        }
        saveAll(context, list)
    }

    @Synchronized
    fun upsertFromNote(context: Context, note: NoteItem, overrideTriggered: Boolean? = null) {
        if (!isSafeId(note.id)) return
        val existing = getByNoteId(context, note.id)
        val triggered = overrideTriggered ?: (
            note.alarmTriggered || (existing?.alarmTriggered == true && note.reminderEnabled)
        )
        val preview = note.content.trim().replace(Regex("\\s+"), " ").take(140)
        upsert(
            context,
            LocalAlarmRecord(
                noteId = note.id,
                ownerUid = note.userId,
                title = note.displayTitle,
                contentPreview = preview,
                colorHex = note.colorHex,
                recurrence = note.recurrence,
                reminderEnabled = note.reminderEnabled,
                reminderAtMillis = note.reminderAtMillis,
                alarmTriggered = triggered && note.reminderEnabled,
                notificationId = note.safeNotificationId,
            ),
        )
    }

    @Synchronized
    fun markTriggered(context: Context, noteId: String): LocalAlarmRecord? {
        if (!isSafeId(noteId)) return null
        val list = getAll(context).toMutableList()
        val index = list.indexOfFirst { it.noteId == noteId }
        if (index < 0) return null
        val updated = list[index].copy(alarmTriggered = true, reminderEnabled = true)
        list[index] = updated
        saveAll(context, list)
        return updated
    }

    @Synchronized
    fun remove(context: Context, noteId: String) {
        if (!isSafeId(noteId)) return
        val filtered = getAll(context).filterNot { it.noteId == noteId }
        saveAll(context, filtered)
    }

    @Synchronized
    fun clearAll(context: Context) {
        purgeLegacyPlaintext(context)
        prefs(context).edit().remove(KEY_ENCRYPTED_RECORDS).commit()
    }

    private fun saveAll(context: Context, records: List<LocalAlarmRecord>) {
        purgeLegacyPlaintext(context)
        val array = JSONArray()
        for (record in records) {
            array.put(
                JSONObject().apply {
                    put("noteId", record.noteId)
                    put("ownerUid", record.ownerUid)
                    put("title", record.title)
                    put("contentPreview", record.contentPreview)
                    put("colorHex", record.colorHex)
                    put("recurrence", record.recurrence)
                    put("reminderEnabled", record.reminderEnabled)
                    put("reminderAtMillis", record.reminderAtMillis)
                    put("alarmTriggered", record.alarmTriggered)
                    put("notificationId", record.notificationId)
                },
            )
        }
        val encrypted = try {
            encrypt(array.toString())
        } catch (_: Exception) {
            // Do not silently fall back to writing plaintext note previews to disk
            return
        }
        prefs(context).edit().putString(KEY_ENCRYPTED_RECORDS, encrypted).commit()
    }
}
