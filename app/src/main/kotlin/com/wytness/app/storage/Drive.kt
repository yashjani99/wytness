package com.wytness.app.storage

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.wytness.seal.CanonicalJson
import com.wytness.seal.hex
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class DriveError(val code: Int, message: String) : IOException(message)

/** Permission to see only the files Wytness itself puts in Drive. */
object DriveAuth {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()
    /** Google lets people untick the permission and still finish, so a token alone is not enough. */
    private fun problem(r: AuthorizationResult) = if (r.accessToken != null && SCOPE in r.grantedScopes) null else "Drive access wasn’t allowed. Try again and leave the Drive permission ticked."
    fun explain(e: Throwable): String { val m = e.message.orEmpty(); return when {
        "UNREGISTERED_ON_API_CONSOLE" in m || "DEVELOPER_ERROR" in m -> "This version of Wytness isn’t registered with Google yet. Your recordings are still saved on this phone."
        "NETWORK" in m.uppercase() -> "Check your internet connection and try again."
        else -> "Please try again."
    } }
    /** Blocking. Null means the user has to connect (again). */
    fun token(c: Context): String? = runCatching { Tasks.await(Identity.getAuthorizationClient(c).authorize(request()), 15, TimeUnit.SECONDS) }.getOrNull()?.takeIf { !it.hasResolution() && problem(it) == null }?.accessToken
    fun connect(a: Activity, ask: (PendingIntent) -> Unit, done: (Boolean, String?) -> Unit) {
        Identity.getAuthorizationClient(a).authorize(request())
            .addOnSuccessListener { if (it.hasResolution()) ask(it.pendingIntent!!) else problem(it).let { p -> done(p == null, p) } }
            .addOnFailureListener { android.util.Log.w("Wytness", "drive", it); done(false, explain(it)) }
    }
    /** Null when connected, otherwise what to tell the user. */
    fun finished(a: Activity, data: android.content.Intent?): String? = runCatching { problem(Identity.getAuthorizationClient(a).getAuthorizationResultFromIntent(data)) }.getOrElse { android.util.Log.w("Wytness", "drive", it); explain(it) }
}

/** The few Drive calls Wytness needs. Blocking; call off the main thread. */
class Drive(private val token: String) {
    fun newIds(n: Int): List<String> = (json("GET", "$API/files/generateIds?count=$n&space=drive")["ids"] as List<*>).map { it as String }

    fun appFolder(): String {
        val q = URLEncoder.encode("name='Wytness' and mimeType='$FOLDER' and 'root' in parents and trashed=false", "UTF-8")
        val found = (json("GET", "$API/files?q=$q&fields=files(id)")["files"] as List<*>).firstOrNull() as Map<*, *>?
        return found?.get("id") as String? ?: createFolder("Wytness", null, newIds(1)[0])
    }

    /** Using an id chosen beforehand makes a retry harmless: Drive answers "already exists". */
    fun createFolder(name: String, parent: String?, id: String): String {
        val meta = buildMap<String, Any> { put("id", id); put("name", name); put("mimeType", FOLDER); if (parent != null) put("parents", listOf(parent)) }
        try { json("POST", "$API/files?fields=id", meta) } catch (e: DriveError) { if (e.code != 409) throw e }
        return id
    }

    fun shareByLink(id: String) { json("POST", "$API/files/$id/permissions?fields=id", mapOf("role" to "reader", "type" to "anyone")) }

    /** Uploads and confirms Drive holds exactly the same bytes. */
    fun upload(f: File, parent: String, id: String, replace: Boolean) {
        val type = when { f.name.endsWith(".mp4") -> "video/mp4"; f.name.endsWith(".json") -> "application/json"; else -> "application/octet-stream" }
        val meta = if (replace) emptyMap() else mapOf("id" to id, "name" to f.name, "parents" to listOf(parent))
        val fields = "fields=md5Checksum"
        val want = MessageDigest.getInstance("MD5").digest(f.readBytes()).hex()
        val got = try {
            val c = open(if (replace) "PATCH" else "POST", if (replace) "$UPLOAD/files/$id?uploadType=resumable&$fields" else "$UPLOAD/files?uploadType=resumable&$fields")
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8"); c.setRequestProperty("X-Upload-Content-Type", type)
            c.doOutput = true; c.outputStream.use { it.write(CanonicalJson.write(meta).toByteArray()) }
            finish(c)
            val session = c.getHeaderField("Location") ?: throw IOException("Drive gave no upload address")
            val u = open("PUT", session); u.doOutput = true; u.setFixedLengthStreamingMode(f.length()); u.setRequestProperty("Content-Type", type)
            u.outputStream.use { o -> f.inputStream().use { it.copyTo(o) } }
            md5(finish(u))
        } catch (e: DriveError) { if (e.code != 409) throw e; md5(finish(open("GET", "$API/files/$id?$fields"))) }
        if (got != want) throw IOException("Drive’s copy of ${f.name} does not match")
    }
    private fun md5(body: String) = Regex("\"md5Checksum\"\\s*:\\s*\"([0-9a-f]{32})\"").find(body)?.groupValues?.get(1)

    private fun open(method: String, url: String): HttpURLConnection {
        require(url.startsWith("https://www.googleapis.com/")) { "unexpected address" }
        return (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            // Android's HTTP client supports PATCH directly.
            requestMethod = method; connectTimeout = 15_000; readTimeout = 30_000; setRequestProperty("Authorization", "Bearer $token")
        }
    }
    private fun finish(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code !in 200..299) throw DriveError(code, "Drive error $code: ${c.errorStream?.bufferedReader()?.use { it.readText() }?.take(300)}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }
    @Suppress("UNCHECKED_CAST")
    private fun json(method: String, url: String, body: Map<String, Any>? = null): Map<String, Any?> {
        val c = open(method, url)
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=UTF-8"); c.outputStream.use { it.write(CanonicalJson.write(body).toByteArray()) } }
        return CanonicalJson.parse(finish(c)) as Map<String, Any?>
    }
    private companion object { const val API = "https://www.googleapis.com/drive/v3"; const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"; const val FOLDER = "application/vnd.google-apps.folder" }
}
