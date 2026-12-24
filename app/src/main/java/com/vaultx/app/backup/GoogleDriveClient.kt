package com.vaultx.app.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

data class DriveHttpResponse(
    val statusCode: Int,
    val body: ByteArray
) {
    val isSuccessful: Boolean get() = statusCode in 200..299
    val bodyText: String get() = String(body, Charsets.UTF_8)
}

interface DriveHttpTransport {
    fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null
    ): DriveHttpResponse
}

class HttpsDriveTransport(
    private val maxResponseBytes: Int = GoogleDriveClient.MAX_DOWNLOAD_BYTES
) : DriveHttpTransport {
    override fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?
    ): DriveHttpResponse {
        require(url.startsWith("https://", ignoreCase = true)) {
            "Refusing non-HTTPS Google Drive request."
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 60_000
            useCaches = false
            // Prevent Bearer OAuth tokens from ever following redirects to third-party origins.
            instanceFollowRedirects = false
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setFixedLengthStreamingMode(body.size)
            }
        }
        return try {
            if (body != null) {
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { readBounded(it, maxResponseBytes) } ?: ByteArray(0)
            DriveHttpResponse(code, bytes)
        } finally {
            conn.disconnect()
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            total += read
            require(total <= maxBytes) { "Drive response exceeded maximum allowed size." }
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }
}

data class DriveBackupFile(
    val id: String,
    val name: String,
    val modifiedTime: String,
    val sizeBytes: Long
)

/**
 * Google Drive API v3 REST client using the narrow `drive.file` OAuth scope.
 * Only ever touches files/folders created by VAULTX inside the visible `VAULTX Backups` folder.
 *
 * SECURITY: Expects ONLY pre-encrypted `.vaultx` archive bytes; never uploads plaintext data.
 */
class GoogleDriveClient(
    private val transport: DriveHttpTransport = HttpsDriveTransport(),
    private val maxRetries: Int = 3
) {
    private fun checkAuthOrThrow(resp: DriveHttpResponse) {
        if (resp.statusCode == 401) {
            throw DriveAuthExpiredException("Google Drive authorization expired (HTTP 401). Please reconnect.")
        }
    }

    fun ensureBackupFolder(accessToken: String): String {
        val safeName = escapeDriveQueryLiteral(FOLDER_NAME)
        val query = "name = '$safeName' and mimeType = '$FOLDER_MIME' and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val listUrl = "$DRIVE_API/files?q=$encodedQ&fields=files(id,name)&spaces=drive"
        val listResp = executeWithRetry("GET", listUrl, authHeaders(accessToken))
        checkAuthOrThrow(listResp)
        check(listResp.isSuccessful) { "Drive folder lookup failed (${listResp.statusCode})." }

        val files = JSONObject(listResp.bodyText).optJSONArray("files") ?: JSONArray()
        if (files.length() > 0) {
            return files.getJSONObject(0).getString("id")
        }

        val metadata = JSONObject()
            .put("name", FOLDER_NAME)
            .put("mimeType", FOLDER_MIME)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val createResp = executeWithRetry(
            "POST",
            "$DRIVE_API/files?fields=id,name",
            authHeaders(accessToken) + ("Content-Type" to "application/json; charset=UTF-8"),
            metadata
        )
        checkAuthOrThrow(createResp)
        check(createResp.isSuccessful) { "Could not create '$FOLDER_NAME' folder (${createResp.statusCode})." }
        return JSONObject(createResp.bodyText).getString("id")
    }

    fun listBackups(accessToken: String, folderId: String): List<DriveBackupFile> {
        val safeFolderId = validateDriveId(folderId, "folder ID")
        val query = "'$safeFolderId' in parents and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val url = "$DRIVE_API/files?q=$encodedQ&orderBy=modifiedTime%20desc&fields=files(id,name,modifiedTime,size)"
        val resp = executeWithRetry("GET", url, authHeaders(accessToken))
        checkAuthOrThrow(resp)
        check(resp.isSuccessful) { "Could not list Drive backups (${resp.statusCode})." }
        val arr = JSONObject(resp.bodyText).optJSONArray("files") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                add(
                    DriveBackupFile(
                        id = f.getString("id"),
                        name = f.getString("name"),
                        modifiedTime = f.optString("modifiedTime"),
                        sizeBytes = f.optString("size", "0").toLongOrNull() ?: 0L
                    )
                )
            }
        }
    }

    fun uploadEncryptedBackup(
        accessToken: String,
        folderId: String,
        fileName: String,
        encryptedBytes: ByteArray
    ): DriveBackupFile {
        require(fileName.endsWith(".vaultx")) { "Only encrypted .vaultx archives may be uploaded." }
        val boundary = "vaultx-${UUID.randomUUID()}"
        val metadataJson = JSONObject()
            .put("name", fileName)
            .put("parents", JSONArray().put(folderId))
            .toString()

        val bodyStream = ByteArrayOutputStream()
        bodyStream.write("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson\r\n".toByteArray(Charsets.UTF_8))
        bodyStream.write("--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
        bodyStream.write(encryptedBytes)
        bodyStream.write("\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8))

        val resp = executeWithRetry(
            "POST",
            "$UPLOAD_API/files?uploadType=multipart&fields=id,name,modifiedTime,size",
            authHeaders(accessToken) + ("Content-Type" to "multipart/related; boundary=$boundary"),
            bodyStream.toByteArray()
        )
        checkAuthOrThrow(resp)
        check(resp.isSuccessful) { "Backup upload failed (${resp.statusCode})." }
        val obj = JSONObject(resp.bodyText)
        return DriveBackupFile(
            id = obj.getString("id"),
            name = obj.getString("name"),
            modifiedTime = obj.optString("modifiedTime"),
            sizeBytes = obj.optString("size", encryptedBytes.size.toString()).toLongOrNull() ?: encryptedBytes.size.toLong()
        )
    }

    fun downloadBackup(accessToken: String, fileId: String): ByteArray {
        val safeFileId = validateDriveId(fileId, "file ID")
        val url = "$DRIVE_API/files/$safeFileId?alt=media"
        val resp = executeWithRetry("GET", url, authHeaders(accessToken))
        checkAuthOrThrow(resp)
        check(resp.isSuccessful) { "Backup download failed (${resp.statusCode})." }
        return resp.body
    }

    fun deleteBackup(accessToken: String, fileId: String): Boolean {
        val safeFileId = validateDriveId(fileId, "file ID")
        val resp = executeWithRetry("DELETE", "$DRIVE_API/files/$safeFileId", authHeaders(accessToken))
        return resp.statusCode == 204 || resp.isSuccessful
    }

    private fun authHeaders(token: String): Map<String, String> =
        mapOf("Authorization" to "Bearer $token")

    private fun executeWithRetry(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray? = null
    ): DriveHttpResponse {
        var lastError: Exception? = null
        var lastResponse: DriveHttpResponse? = null
        for (attempt in 1..maxRetries) {
            try {
                val resp = transport.request(method, url, headers, body)
                if (resp.isSuccessful || (resp.statusCode != 429 && resp.statusCode < 500)) {
                    return resp
                }
                lastResponse = resp
            } catch (e: Exception) {
                lastError = e
            }
        }
        return lastResponse ?: throw (lastError ?: IllegalStateException("Drive request failed."))
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val FOLDER_NAME = "VAULTX Backups"
        const val MAX_DOWNLOAD_BYTES = 128 * 1024 * 1024 // 128 MiB cap against OOM DoS
        private val DRIVE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,200}$")
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val DRIVE_API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"

        fun validateDriveId(raw: String, label: String = "Drive ID"): String {
            require(DRIVE_ID_REGEX.matches(raw)) { "Invalid $label format." }
            return raw
        }

        fun escapeDriveQueryLiteral(raw: String): String =
            raw.replace("\\", "\\\\").replace("'", "\\'")
    }
}
