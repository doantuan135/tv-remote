package vn.giadinh.tvremote.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

data class AppRelease(
    val version: String,
    val tag: String,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
)

/** Kiem tra ban phat hanh moi nhat tren GitHub Releases (repo cong khai, khong can token). */
object AppUpdate {
    private const val REPO = "doantuan135/tv-remote"
    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val DOWNLOAD_PREFIX = "https://github.com/$REPO/releases/download/"

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchLatest(client: OkHttpClient = defaultClient): AppRelease? {
        val request = Request.Builder()
            .url(LATEST_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "RemoteTivi-Android")
            .build()
        val body = fetch(client, request)
        return parseRelease(body)
    }

    internal fun parseRelease(jsonText: String): AppRelease? {
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
        if (root.text("draft") == "true" || root.text("prerelease") == "true") return null
        val tag = root.text("tag_name")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val version = normalizeVersion(tag) ?: return null
        val notes = root.text("body").orEmpty().trim()
        val assets = (root["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val apk = assets.firstOrNull { asset ->
            val name = asset.text("name").orEmpty()
            val url = asset.text("browser_download_url").orEmpty()
            name.endsWith(".apk", ignoreCase = true) && url.startsWith(DOWNLOAD_PREFIX)
        } ?: return null
        val apkUrl = apk.text("browser_download_url") ?: return null
        val apkSize = apk.text("size")?.toLongOrNull() ?: 0L
        return AppRelease(version, tag, notes, apkUrl, apkSize)
    }

    /** So sanh phien ban dang 1.2 < 1.3 < 1.10; chuoi khong hop le tra ve false. */
    fun isNewer(remote: String, current: String): Boolean {
        val r = parseParts(remote) ?: return false
        val c = parseParts(current) ?: return false
        val max = maxOf(r.size, c.size)
        for (i in 0 until max) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun normalizeVersion(tag: String): String? =
        tag.trim().removePrefix("v").removePrefix("V").takeIf { parseParts(it) != null }

    private fun parseParts(version: String): List<Int>? {
        val clean = version.trim().removePrefix("v").removePrefix("V")
        if (clean.isEmpty()) return null
        val parts = clean.split('.')
        val nums = parts.map { it.toIntOrNull() ?: return null }
        return if (nums.any { it < 0 }) null else nums
    }

    private suspend fun fetch(client: OkHttpClient, request: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(IOException("Không kiểm tra được cập nhật. Kiểm tra mạng.", e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        if (cont.isActive) cont.resumeWithException(IOException("GitHub trả lỗi ${res.code}"))
                        return
                    }
                    val text = res.body.string()
                    if (cont.isActive) cont.resume(text)
                }
            }
        })
    }
}
