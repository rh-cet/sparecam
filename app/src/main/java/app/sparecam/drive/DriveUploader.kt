package app.sparecam.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class DriveAuthException(message: String) : IOException(message)

data class DriveFile(val id: String, val link: String)

/**
 * Uploads a recording into Drive › ZpareCam › <camera name>, using an access
 * token that a viewer handed over (see [DriveAccess]). The token only allows
 * the app to see files it created itself.
 */
object DriveUploader {
    private const val API = "https://www.googleapis.com/drive/v3"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    private const val FOLDER_TYPE = "application/vnd.google-apps.folder"
    const val ROOT_FOLDER = "ZpareCam"

    suspend fun upload(token: String, file: File, cameraName: String, title: String): DriveFile =
        withContext(Dispatchers.IO) {
            val root = folder(token, ROOT_FOLDER, parent = null)
            val cameraFolder = folder(token, cameraName.ifBlank { "Camera" }, parent = root)
            uploadFile(token, file, title, cameraFolder)
        }

    /** Finds a folder the app made before, or makes it. */
    private fun folder(token: String, name: String, parent: String?): String {
        val safe = name.replace("\\", "\\\\").replace("'", "\\'")
        val inParent = if (parent == null) "'root' in parents" else "'$parent' in parents"
        val q = "name = '$safe' and mimeType = '$FOLDER_TYPE' and trashed = false and $inParent"
        val url = "$API/files?fields=files(id)&spaces=drive&q=" + URLEncoder.encode(q, "UTF-8")
        val found = JSONObject(request("GET", url, token)).optJSONArray("files")
        if (found != null && found.length() > 0) return found.getJSONObject(0).getString("id")

        val body = JSONObject()
            .put("name", name)
            .put("mimeType", FOLDER_TYPE)
            .apply { if (parent != null) put("parents", org.json.JSONArray().put(parent)) }
        return JSONObject(request("POST", "$API/files?fields=id", token, body.toString())).getString("id")
    }

    private fun uploadFile(token: String, file: File, title: String, parent: String): DriveFile {
        // 1. Start a resumable upload and get the address to send the file to.
        val start = URL("$UPLOAD/files?uploadType=resumable&fields=id,webViewLink").openConnection() as HttpURLConnection
        val metadata = JSONObject()
            .put("name", title)
            .put("mimeType", "video/mp4")
            .put("parents", org.json.JSONArray().put(parent))
            .toString()
            .toByteArray()
        start.requestMethod = "POST"
        start.doOutput = true
        start.setRequestProperty("Authorization", "Bearer $token")
        start.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        start.setRequestProperty("X-Upload-Content-Type", "video/mp4")
        start.setRequestProperty("X-Upload-Content-Length", file.length().toString())
        start.setFixedLengthStreamingMode(metadata.size)
        start.outputStream.use { it.write(metadata) }
        check(start, "start the upload")
        val location = start.getHeaderField("Location") ?: throw IOException("Drive gave no upload address")
        start.disconnect()

        // 2. Send the file.
        val put = URL(location).openConnection() as HttpURLConnection
        put.requestMethod = "PUT"
        put.doOutput = true
        put.connectTimeout = 30_000
        put.readTimeout = 120_000
        put.setRequestProperty("Content-Type", "video/mp4")
        put.setFixedLengthStreamingModeCompat(file.length())
        file.inputStream().use { input -> put.outputStream.use { out -> input.copyTo(out, 256 * 1024) } }
        val text = check(put, "upload the file")
        put.disconnect()
        val json = JSONObject(text)
        return DriveFile(
            id = json.getString("id"),
            link = json.optString("webViewLink").ifBlank { "https://drive.google.com/file/d/${json.getString("id")}/view" },
        )
    }

    private fun HttpURLConnection.setFixedLengthStreamingModeCompat(length: Long) = setFixedLengthStreamingMode(length)

    private fun request(method: String, url: String, token: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 30_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            val bytes = body.toByteArray()
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
        }
        val text = check(c, "talk to Drive")
        c.disconnect()
        return text
    }

    /** Returns the response body, or throws; a 401 means the viewer's Drive access has expired. */
    private fun check(c: HttpURLConnection, doing: String): String {
        val code = c.responseCode
        if (code == 401 || code == 403) {
            val err = c.errorStream?.bufferedReader()?.readText().orEmpty()
            throw DriveAuthException("Drive refused to $doing ($code): ${err.take(300)}")
        }
        if (code !in 200..299) {
            val err = c.errorStream?.bufferedReader()?.readText().orEmpty()
            throw IOException("Couldn't $doing ($code): ${err.take(300)}")
        }
        return c.inputStream.bufferedReader().readText()
    }
}
