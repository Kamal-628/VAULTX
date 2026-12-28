package com.vaultx.app.backup

import com.vaultx.app.storage.BoundedStreamReader
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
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
        val parsedUrl = validateDriveUrl(url)
        val conn = (parsedUrl.openConnection() as HttpURLConnection).apply {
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
            val bytes = stream?.use {
                BoundedStreamReader.readBytesBounded(it, maxResponseBytes, "Drive response exceeded maximum allowed size.")
            } ?: ByteArray(0)
            DriveHttpResponse(code, bytes)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        val ALLOWED_DRIVE_HOSTS: Set<String> = setOf("www.googleapis.com")

        fun validateDriveUrl(url: String): URL {
            val uri = runCatching { URI(url) }.getOrElse {
                throw IllegalArgumentException("Invalid Google Drive request URL.")
            }
            require(uri.scheme.equals("https", ignoreCase = true)) {
                "Refusing non-HTTPS Google Drive request."
            }
            require(uri.rawUserInfo == null) {
                "Refusing Google Drive URL containing userinfo."
            }
            val host = uri.host?.lowercase(Locale.ROOT)
            require(host != null && host in ALLOWED_DRIVE_HOSTS) {
                "Refusing Google Drive request to unexpected host."
            }
            return uri.toURL()
        }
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
    private val maxRetries: Int = 3,
    private val initialBackoffMs: Long = 200L,
    private val backoffSleeper: (Long) -> Unit = { ms -> Thread.sleep(ms) }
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
            return validateDriveId(files.getJSONObject(0).getString("id"), "folder ID")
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
        return validateDriveId(JSONObject(createResp.bodyText).getString("id"), "folder ID")
    }

    fun listBackups(accessToken: String, folderId: String): List<DriveBackupFile> {
        val safeFolderId = validateDriveId(folderId, "folder ID")
        val query = "'$safeFolderId' in parents and trashed = false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val results = mutableListOf<DriveBackupFile>()
        var pageToken: String? = null
        var pagesFetched = 0
        do {
            val tokenParam = if (!pageToken.isNullOrBlank()) {
                "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
            } else ""
            val url = "$DRIVE_API/files?q=$encodedQ&orderBy=modifiedTime%20desc&pageSize=100$tokenParam&fields=nextPageToken,files(id,name,modifiedTime,size)"
            val resp = executeWithRetry("GET", url, authHeaders(accessToken))
            checkAuthOrThrow(resp)
            if (resp.statusCode == 404) {
                throw DriveNotFoundException("Google Drive backup folder was not found (HTTP 404).")
            }
            check(resp.isSuccessful) { "Could not list Drive backups (${resp.statusCode})." }
            val json = JSONObject(resp.bodyText)
            val arr = json.optJSONArray("files") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                results += DriveBackupFile(
                    id = validateDriveId(f.getString("id"), "file ID"),
                    name = f.getString("name"),
                    modifiedTime = f.optString("modifiedTime"),
                    sizeBytes = f.optString("size", "0").toLongOrNull() ?: 0L
                )
            }
            pageToken = json.optString("nextPageToken", "").takeIf { it.isNotBlank() }
            pagesFetched++
        } while (pageToken != null && pagesFetched < MAX_LIST_PAGES)
        return results
    }

    fun uploadEncryptedBackup(
        accessToken: String,
        folderId: String,
        fileName: String,
        encryptedBytes: ByteArray
    ): DriveBackupFile {
        val safeFolderId = validateDriveId(folderId, "folder ID")
        require(
            fileName.endsWith(".vaultx") &&
                !fileName.contains('/') &&
                !fileName.contains('\\') &&
                !fileName.contains('\r') &&
                !fileName.contains('\n') &&
                !fileName.contains('\u0000')
        ) { "Only encrypted .vaultx archives with safe filenames may be uploaded." }
        val boundary = "vaultx-${UUID.randomUUID()}"
        val metadataJson = JSONObject()
            .put("name", fileName)
            .put("parents", JSONArray().put(safeFolderId))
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
        if (resp.statusCode == 404) {
            throw DriveNotFoundException("Google Drive backup folder was not found (HTTP 404).")
        }
        check(resp.isSuccessful) { "Backup upload failed (${resp.statusCode})." }
        val obj = JSONObject(resp.bodyText)
        return DriveBackupFile(
            id = validateDriveId(obj.getString("id"), "file ID"),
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
        checkAuthOrThrow(resp)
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
        val isIdempotent = method.equals("GET", ignoreCase = true) || method.equals("DELETE", ignoreCase = true)
        val attempts = if (isIdempotent) maxRetries.coerceAtLeast(1) else 1
        var lastError: Exception? = null
        var lastResponse: DriveHttpResponse? = null
        for (attempt in 1..attempts) {
            try {
                val resp = transport.request(method, url, headers, body)
                if (resp.isSuccessful || (resp.statusCode != 429 && resp.statusCode < 500)) {
                    return resp
                }
                lastResponse = resp
            } catch (e: Exception) {
                lastError = e
            }
            if (attempt < attempts && initialBackoffMs > 0L) {
                val delayMs = (initialBackoffMs * (1L shl (attempt - 1))).coerceAtMost(MAX_BACKOFF_MS)
                runCatching { backoffSleeper(delayMs) }
            }
        }
        return lastResponse ?: throw (lastError ?: IllegalStateException("Drive request failed."))
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val FOLDER_NAME = "VAULTX Backups"
        const val MAX_DOWNLOAD_BYTES = 128 * 1024 * 1024 // 128 MiB cap against OOM DoS
        private const val MAX_LIST_PAGES = 20
        private const val MAX_BACKOFF_MS = 2_000L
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
