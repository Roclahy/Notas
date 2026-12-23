package com.omgodse.notally.backup

import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cliente HTTPS mínimo para Drive v3. Solo opera sobre los archivos creados
 * por Notas con el scope restringido por archivo (drive.file).
 *
 * No se suben archivos sin cifrar. Se usa upload resumable para evitar
 * almacenar una copia completa del archivo dentro de un cuerpo multipart.
 */
internal object RoseDriveApi {
    private const val API = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    private const val MIME = "application/octet-stream"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    private const val SMALL_BACKUP = 5L * 1024L * 1024L
    @Volatile private var cachedFolder: Pair<String, String>? = null

    private fun connection(url: String, method: String, token: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 80_000
            useCaches = false
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }

    private fun checkResponse(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) {
            // No registrar token, contraseña ni datos de usuario en los errores.
            // Solo se conserva el motivo técnico de Drive (p. ej. storageQuotaExceeded).
            val reason = try {
                c.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?.let { Regex(""""reason"\s*:\s*"(\w+)"""").find(it)?.groupValues?.get(1) }
            } catch (_: Exception) { null }
            throw java.io.IOException("Google Drive HTTP $code" + (reason?.let { " $it" } ?: ""))
        }
        return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun getJson(url: String, token: String): JSONObject {
        val c = connection(url,"GET",token)
        return try { JSONObject(checkResponse(c)) } finally { c.disconnect() }
    }

    private fun postJson(url: String, token: String, data: JSONObject): JSONObject {
        val c = connection(url,"POST",token).apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        return try {
            c.outputStream.use { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
            JSONObject(checkResponse(c))
        } finally { c.disconnect() }
    }

    private fun lookupFolder(token: String): String? {
        val q = "name = 'Notas' and mimeType = '$FOLDER_MIME' and trashed = false"
        val url = "$API?spaces=drive&pageSize=50&fields=nextPageToken,files(id,name)" +
            "&q=" + URLEncoder.encode(q,"UTF-8")
        val files = getJson(url,token).optJSONArray("files") ?: return null
        for (i in 0 until files.length()) {
            val id = files.optJSONObject(i)?.optString("id")
            if (!id.isNullOrBlank()) return id
        }
        return null
    }

    private fun folder(token: String): String {
        // Cache ligada a la autorización actual; no mezclar carpetas de cuentas.
        val key = MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8))
            .take(12).joinToString("") { "%02x".format(it) }
        cachedFolder?.takeIf { it.first == key }?.second?.let { return it }
        val id = lookupFolder(token) ?: postJson("$API?fields=id,name", token,
            JSONObject().put("name", "Notas").put("mimeType", FOLDER_MIME)).getString("id")
        cachedFolder = key to id
        return id
    }

    /**
     * Para archivos cifrados pequeños, Drive recomienda multipart: metadatos
     * y contenido en un único POST. Evita abrir una sesión resumable extra.
     */
    private fun uploadSmallEncrypted(token: String, parent: String, file: File, name: String) {
        val boundary = "RoseEncrypted" + UUID.randomUUID().toString().replace("-", "")
        val meta = JSONObject().put("name", name)
            .put("mimeType", MIME).put("parents", JSONArray().put(parent))
        val before = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
            meta.toString() + "\r\n--$boundary\r\nContent-Type: $MIME\r\n\r\n")
            .toByteArray(Charsets.UTF_8)
        val after = "\r\n--$boundary--\r\n".toByteArray(Charsets.US_ASCII)
        val url = "$UPLOAD?uploadType=multipart&fields=id,name"
        val request = connection(url, "POST", token).apply {
            doOutput = true
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            setFixedLengthStreamingMode(file.length() + before.size + after.size)
        }
        try {
            request.outputStream.use { output ->
                output.write(before)
                file.inputStream().use { it.copyTo(output, 64 * 1024) }
                output.write(after)
            }
            checkResponse(request)
        } finally { request.disconnect() }
    }

    private const val CHUNK = 1024 * 1024 // múltiplo de 256 KiB, como exige Drive

    private fun httpCode(error: java.io.IOException): Int? =
        Regex("""HTTP (\d{3})""").find(error.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()

    /** Sesión reanudable: cada trozo se reintenta y continúa donde Drive lo dejó. */
    private fun uploadEncrypted(token: String, parent: String, file: File, name: String,
                                cancelled: () -> Boolean) {
        val metadata = JSONObject()
            .put("name",name)
            .put("mimeType",MIME)
            .put("parents", JSONArray().put(parent))
        val total = file.length()
        val start = connection("$UPLOAD?uploadType=resumable&fields=id,name", "POST", token).apply {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("X-Upload-Content-Type", MIME)
            setRequestProperty("X-Upload-Content-Length", total.toString())
        }
        val session = try {
            start.outputStream.use { it.write(metadata.toString().toByteArray(Charsets.UTF_8)) }
            checkResponse(start)
            requireNotNull(start.getHeaderField("Location")) { "Missing Drive upload session" }
        } finally { start.disconnect() }
        require(session.startsWith("https://www.googleapis.com/")) { "Unexpected Drive upload endpoint" }

        var offset = 0L
        var failures = 0
        java.io.RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(CHUNK)
            while (offset < total) {
                if (cancelled()) throw java.io.IOException("Cancelled")
                val length = minOf(CHUNK.toLong(), total - offset).toInt()
                raf.seek(offset)
                raf.readFully(buffer, 0, length)
                try {
                    offset = putChunk(session, token, buffer, length, offset, total)
                    failures = 0
                } catch (error: java.io.IOException) {
                    val code = httpCode(error)
                    // Un 4xx (sesión caducada, permisos) no mejora al repetir el trozo.
                    if (code != null && code in 400..499 && code != 408 && code != 429) throw error
                    if (++failures > 4 || cancelled()) throw error
                    try { Thread.sleep(2_000L * failures) } catch (_: InterruptedException) {
                        throw error
                    }
                    offset = queryOffset(session, token, total)
                }
            }
        }
    }

    private fun parseNext(range: String?): Long =
        range?.substringAfter('-', "")?.trim()?.toLongOrNull()?.plus(1) ?: 0L

    /** Envía un trozo y devuelve el siguiente desplazamiento confirmado por Drive. */
    private fun putChunk(session: String, token: String, buffer: ByteArray, length: Int,
                         offset: Long, total: Long): Long {
        val c = connection(session, "PUT", token).apply {
            doOutput = true
            setRequestProperty("Content-Type", MIME)
            setRequestProperty("Content-Range", "bytes $offset-${offset + length - 1}/$total")
            setFixedLengthStreamingMode(length)
        }
        return try {
            c.outputStream.use { it.write(buffer, 0, length) }
            when (val code = c.responseCode) {
                308 -> parseNext(c.getHeaderField("Range"))
                200, 201 -> total
                else -> throw java.io.IOException("Google Drive HTTP $code")
            }
        } finally { c.disconnect() }
    }

    private fun queryOffset(session: String, token: String, total: Long): Long {
        val c = connection(session, "PUT", token).apply {
            doOutput = true
            setRequestProperty("Content-Range", "bytes */$total")
            setFixedLengthStreamingMode(0)
        }
        return try {
            c.outputStream.close()
            when (val code = c.responseCode) {
                308 -> parseNext(c.getHeaderField("Range"))
                200, 201 -> total
                else -> throw java.io.IOException("Google Drive HTTP $code")
            }
        } finally { c.disconnect() }
    }

    private const val DAY_MS = 86_400_000L

    private fun parseCreated(value: String): Long? = try {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.parse(value.take(19))?.time
    } catch (_: Exception) { null }

    /**
     * Historial: las 10 copias más recientes, una por día durante 14 días y una por
     * semana durante 8 semanas. Una edición mala de hoy no borra la copia buena de ayer.
     */
    private fun pruneHistory(token: String, folder: String) {
        val q = "'$folder' in parents and trashed = false"
        val url = "$API?fields=files(id,name,createdTime)&pageSize=100&" +
            "orderBy=createdTime%20desc&q=" + URLEncoder.encode(q,"UTF-8")
        val files = getJson(url,token).optJSONArray("files") ?: return
        val now = System.currentTimeMillis()
        val days = HashSet<Long>()
        val weeks = HashSet<Long>()
        var rank = 0
        for (i in 0 until files.length()) {
            val item = files.optJSONObject(i) ?: continue
            val name = item.optString("name")
            if (!name.matches(Regex("Notas-[0-9]{8}-[0-9]{6}\\.rnotas"))) continue
            val created = parseCreated(item.optString("createdTime")) ?: continue
            val day = created / DAY_MS
            val week = (day + 3) / 7 // semanas que empiezan en lunes
            val age = now - created
            rank++
            val firstOfDay = days.add(day)
            val firstOfWeek = weeks.add(week)
            val keep = rank <= 10 ||
                (age <= 14 * DAY_MS && firstOfDay) ||
                (age <= 56 * DAY_MS && firstOfWeek)
            if (keep) continue
            val id = item.optString("id")
            if (id.isBlank()) continue
            try {
                val c = connection("$API/" + URLEncoder.encode(id,"UTF-8"),"DELETE",token)
                try { if (c.responseCode !in 200..299) throw java.io.IOException() }
                finally { c.disconnect() }
            } catch (_: Exception) {
                // Fallo no fatal: la copia nueva ya se subió correctamente.
            }
        }
    }

    data class RemoteBackup(val id: String, val name: String, val createdTime: String, val bytes: Long)

    fun listBackups(token: String): List<RemoteBackup> {
        val parent = lookupFolder(token) ?: return emptyList()
        val q = "'$parent' in parents and trashed = false"
        val url = "$API?spaces=drive&pageSize=100&fields=files(id,name,createdTime,size)" +
            "&orderBy=createdTime%20desc&q=" + URLEncoder.encode(q, "UTF-8")
        val items = getJson(url, token).optJSONArray("files") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val id = item.optString("id")
                if (id.isNotBlank() && name.matches(
                        Regex("Notas-[0-9]{8}-[0-9]{6}\\.rnotas"))) {
                    add(RemoteBackup(id, name, item.optString("createdTime"), item.optLong("size", 0L)))
                }
            }
        }
    }

    /** Descarga cifrada con límite de tamaño; nunca guarda un ZIP legible. */
    fun download(token: String, id: String, destination: File) {
        require(id.matches(Regex("[A-Za-z0-9_-]+")))
        val url = "$API/" + URLEncoder.encode(id, "UTF-8") + "?alt=media"
        val connection = connection(url, "GET", token)
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw java.io.IOException("Google Drive HTTP $status")
            val limit = 500L * 1024L * 1024L
            require(connection.contentLengthLong <= limit || connection.contentLengthLong < 0)
            var read = 0L
            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val amount = input.read(buffer)
                        if (amount < 0) break
                        read += amount
                        if (read > limit) throw java.io.IOException("Backup too large")
                        output.write(buffer, 0, amount)
                    }
                }
            }
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    fun backup(context: Context, token: String, encryptedFile: File, filename: String,
               cancelled: () -> Boolean = { false }) {
        require(filename.matches(Regex("Notas-[0-9]{8}-[0-9]{6}\\.rnotas")))
        var destination = folder(token)
        try {
            send(token, destination, encryptedFile, filename, cancelled)
        } catch (error: java.io.IOException) {
            // La carpeta pudo borrarse o moverse a la papelera desde Drive:
            // olvidar la caché, buscarla o crearla de nuevo y reintentar una vez.
            if (httpCode(error) != 404) throw error
            cachedFolder = null
            destination = folder(token)
            send(token, destination, encryptedFile, filename, cancelled)
        }
        try { pruneHistory(token, destination) } catch (_: Exception) { /* no fatal */ }
    }

    private fun send(token: String, destination: String, file: File, name: String,
                     cancelled: () -> Boolean) {
        if (file.length() <= SMALL_BACKUP) uploadSmallEncrypted(token, destination, file, name)
        else uploadEncrypted(token, destination, file, name, cancelled)
    }
}
