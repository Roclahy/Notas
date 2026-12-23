package com.omgodse.notally.backup

import android.content.Context
import android.preference.PreferenceManager
import androidx.lifecycle.MutableLiveData
import com.omgodse.notally.room.BaseNote
import com.omgodse.notally.security.PinSecurity
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Estado verificable del último respaldo cifrado que Drive aceptó con HTTP 2xx.
 * "Sincronizado" significa incluido en ese respaldo, NO edición bidireccional.
 *
 * No se almacena contenido, título, correo, PIN ni token en estas preferencias.
 * Solo SHA-256 de cada versión de nota; el ZIP cifrado se sube por separado.
 */
object RoseDriveState {
    private const val PREFS = "rose_google_drive"
    private const val BACKED_UP = "uploaded_note_hashes"
    private const val BACKED_UP_SETTINGS = "uploaded_settings_hash"
    val trackedSettings = setOf(
        "theme", "view", "dateFormat", "textSize",
        "maxItemsToDisplayInList.v1", "maxLinesToDisplayInNote.v1",
        "maxLinesToDisplayInTitle", "uiLanguage", BackupMediaPolicy.INCLUDE_AUTO_IMAGES
    )
    val revision = MutableLiveData(0L)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(c: Context): Boolean = prefs(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, enabled: Boolean) {
        val editor = prefs(c).edit().putBoolean("enabled", enabled)
        if (!enabled) {
            editor.remove(BACKED_UP).remove(BACKED_UP_SETTINGS).remove("last_upload")
                .remove("needs_authorization").remove("last_failure").remove("uploading")
                .remove("queued").remove("changes_during_upload")
                .remove("waiting_for_connection").remove("last_backup_bytes").remove("photos_hash")
        }
        editor.apply()
        invalidate()
    }

    fun fingerprint(note: BaseNote): String {
        // data class toString() comprende cuerpo, título, tareas, medios,
        // carpeta, etiquetas, pin, recordatorios y formato; no depende del timestamp.
        val input = note.toString().toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(input)
        return hash.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun snapshot(notes: List<BaseNote>): Map<Long, String> =
        notes.associate { it.id to fingerprint(it) }

    fun settingsFingerprint(c: Context): String {
        val values = PreferenceManager.getDefaultSharedPreferences(c).all
        val preferenceText = trackedSettings.sorted().joinToString("\\n") { key ->
            key + "=" + (values[key]?.toString() ?: "")
        }
        val foldersText = com.omgodse.notally.room.NotallyDatabase
            .getDatabase(c.applicationContext as android.app.Application)
            .getNotebookFolderDao().listSnapshot()
            .joinToString("\\n") { "${it.id}|${it.name}|${it.passwordHash}|${it.createdAt}|${it.wallpaperName}" }
        val pinsText = PinSecurity.backupHashes(c)
            .toSortedMap().entries.joinToString("\\n") { "${it.key}:${it.value}" }
        val canonical = preferenceText + "\\nfolders=" + foldersText +
            "\\npin_hashes=" + pinsText
        return MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    // Interpretar el JSON de todas las notas en cada comprobación era costoso.
    @Volatile private var parsedCache: Pair<String, Map<Long, String>>? = null

    private fun previous(c: Context): Map<Long, String> {
        val encoded = prefs(c).getString(BACKED_UP, null) ?: return emptyMap()
        parsedCache?.takeIf { it.first == encoded }?.let { return it.second }
        return parseBackedUp(encoded).also { parsedCache = encoded to it }
    }

    private fun parseBackedUp(encoded: String): Map<Long, String> {
        return try {
            val json = JSONObject(encoded)
            val out = LinkedHashMap<Long, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                out[key.toLong()] = json.getString(key)
            }
            out
        } catch (_: Exception) { emptyMap() }
    }

    fun noteSynced(c: Context, note: BaseNote): Boolean =
        enabled(c) && !needsAuthorization(c) && lastUpload(c) > 0 &&
            previous(c)[note.id] == fingerprint(note)

    fun allSynced(c: Context, notes: List<BaseNote>): Boolean =
        enabled(c) && !needsAuthorization(c) && lastUpload(c) > 0 &&
            previous(c) == snapshot(notes) &&
            prefs(c).getString(BACKED_UP_SETTINGS, null) == settingsFingerprint(c)

    fun lastBackupBytes(c: Context): Long = prefs(c).getLong("last_backup_bytes", 0L)

    /** Huella de los adjuntos; cambia al añadir o quitar fotos y audios. */
    fun photosFingerprint(notes: List<BaseNote>): String {
        val names = notes.flatMap { note ->
            note.images.map { it.name } + note.audios.map { it.name }
        }.sorted()
        return MessageDigest.getInstance("SHA-256")
            .digest(names.joinToString("\n").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /**
     * Hay fotos en las notas que ninguna copia de Drive contiene todavía.
     * Las copias automáticas son solo texto: el texto puede estar sincronizado
     * y las fotos pendientes a la vez.
     */
    fun photosPending(c: Context, notes: List<BaseNote>): Boolean =
        enabled(c) && notes.any { it.images.isNotEmpty() || it.audios.isNotEmpty() } &&
            prefs(c).getString("photos_hash", null) != photosFingerprint(notes)

    fun markUploaded(c: Context, recorded: Map<Long, String>, settingsHash: String, bytes: Long,
                     photosHash: String? = null) {
        val json = JSONObject()
        for ((id, hash) in recorded) json.put(id.toString(), hash)
        // Se confirma SOLO después de completar la carga cifrada a Drive.
        prefs(c).edit().putString(BACKED_UP, json.toString())
            .putString(BACKED_UP_SETTINGS, settingsHash)
            .putLong("last_upload", System.currentTimeMillis())
            .putLong("last_backup_bytes", bytes)
            .putBoolean("needs_authorization", false)
            .putBoolean("uploading", false).putBoolean("queued", false)
            .apply { if (photosHash != null) putString("photos_hash", photosHash) }
            .remove("last_failure").remove("waiting_for_connection").commit()
        invalidate()
    }

    /** Trabajo redundante: no modificar la fecha del último respaldo real. */
    fun markAlreadyCurrent(c: Context) {
        prefs(c).edit().putBoolean("uploading", false).putBoolean("queued", false)
            .remove("last_failure").remove("waiting_for_connection").apply()
        invalidate()
    }

    fun markNeedsAuthorization(c: Context) {
        prefs(c).edit().putBoolean("needs_authorization", true)
            .putBoolean("uploading", false).putBoolean("queued", false)
            .remove("waiting_for_connection").apply()
        invalidate()
    }

    fun needsAuthorization(c: Context): Boolean =
        prefs(c).getBoolean("needs_authorization", false)

    /** Autorización OAuth obtenida: NO significa que exista una copia subida. */
    fun markAuthorized(c: Context) {
        prefs(c).edit().putBoolean("needs_authorization", false)
            .putBoolean("uploading", false).remove("last_failure")
            .remove("waiting_for_connection").apply()
        invalidate()
    }

    fun markQueued(c: Context) {
        prefs(c).edit().putBoolean("queued", true).apply()
        invalidate()
    }

    /** Se produjo una edición mientras la copia actual se estaba enviando. */
    fun markDirty(c: Context) {
        prefs(c).edit().putBoolean("changes_during_upload", true).apply()
        invalidate()
    }

    /** Consumir una sola vez el indicador de cambios concurrentes. */
    fun consumeDirty(c: Context): Boolean {
        val state = prefs(c)
        val dirty = state.getBoolean("changes_during_upload", false)
        state.edit().putBoolean("changes_during_upload", false).commit()
        return dirty
    }

    /** Un proceso anterior pudo morir durante una subida. */
    fun resetInterruptedUpload(c: Context) {
        // "queued" de la antigua cola podía sobrevivir al cambio de versión
        // aunque ya no existiese un trabajo de WorkManager ejecutable.
        prefs(c).edit().putBoolean("uploading", false)
            .putBoolean("queued", false).apply()
        invalidate()
    }

    fun isQueued(c: Context): Boolean = prefs(c).getBoolean("queued", false)

    fun markStarted(c: Context) {
        prefs(c).edit().putBoolean("uploading", true)
            .remove("waiting_for_connection").remove("last_failure").apply()
        invalidate()
    }

    /**
     * La copia pendiente permanece sin marcarse como completada.
     * Una interrupción de red no se registra como fallo del servidor.
     */
    fun markWaitingForConnection(c: Context) {
        prefs(c).edit().putBoolean("uploading", false)
            .putBoolean("queued", true).putBoolean("waiting_for_connection", true)
            .remove("last_failure").apply()
        invalidate()
    }

    fun isWaitingForConnection(c: Context): Boolean =
        prefs(c).getBoolean("waiting_for_connection", false)

    /** Solo diagnósticos genéricos, sin tokens ni contenido de las notas. */
    fun markFailed(c: Context, reason: String) {
        prefs(c).edit().putBoolean("uploading", false)
            .putString("last_failure", reason).putBoolean("queued", false)
            .remove("waiting_for_connection").apply()
        invalidate()
    }

    fun isUploading(c: Context): Boolean = prefs(c).getBoolean("uploading", false)

    fun lastFailure(c: Context): String? = prefs(c).getString("last_failure", null)

    fun lastUpload(c: Context): Long = prefs(c).getLong("last_upload", 0L)

    fun invalidate() {
        revision.postValue(System.nanoTime())
    }
}
