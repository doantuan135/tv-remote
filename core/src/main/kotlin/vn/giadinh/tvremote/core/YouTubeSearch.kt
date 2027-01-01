package vn.giadinh.tvremote.core

import java.io.IOException
import java.net.URLEncoder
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

data class YouTubeVideo(
    val id: String,
    val title: String,
    val channel: String,
    val duration: String?,
)

/** Tim kiem video YouTube tren dien thoai, khong can khoa API. */
object YouTubeSearch {
    private val MARKERS = listOf("var ytInitialData = ", "window[\"ytInitialData\"] = ")
    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun search(query: String, limit: Int = 8, client: OkHttpClient = defaultClient): List<YouTubeVideo> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val request = Request.Builder()
            .url("https://www.youtube.com/results?search_query=$encoded&hl=vi&gl=VN")
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "vi-VN,vi;q=0.9")
            .build()
        val html = fetch(client, request)
        return parseResults(html, limit)
    }

    private suspend fun fetch(client: OkHttpClient, request: Request): String = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(IOException("Không tìm được YouTube. Kiểm tra kết nối mạng.", e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        if (cont.isActive) cont.resumeWithException(IOException("YouTube trả lỗi ${res.code}"))
                        return
                    }
                    val body = res.body.string()
                    if (cont.isActive) cont.resume(body)
                }
            }
        })
    }

    internal fun parseResults(html: String, limit: Int = 8): List<YouTubeVideo> {
        val jsonText = MARKERS.firstNotNullOfOrNull { extractJsonObject(html, it) } ?: return emptyList()
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return emptyList()
        val sections = root.obj("contents")
            ?.obj("twoColumnSearchResultsRenderer")
            ?.obj("primaryContents")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?: return emptyList()

        val seen = HashSet<String>()
        val results = mutableListOf<YouTubeVideo>()
        for (section in sections.filterIsInstance<JsonObject>()) {
            val items = section.obj("itemSectionRenderer")?.arr("contents") ?: continue
            for (item in items.filterIsInstance<JsonObject>()) {
                val renderer = item.obj("videoRenderer") ?: continue
                val id = renderer.text("videoId")?.takeIf(VIDEO_ID::matches) ?: continue
                if (!seen.add(id)) continue
                val title = renderer.obj("title")?.readRuns() ?: continue
                val channel = renderer.obj("ownerText")?.readRuns().orEmpty()
                val duration = renderer.obj("lengthText")?.text("simpleText")
                results += YouTubeVideo(id, title, channel, duration)
                if (results.size >= limit) return results
            }
        }
        return results
    }

    /** Cat dung doi tuong JSON can bang sau [marker], tranh vo khi tieu de co chuoi script. */
    internal fun extractJsonObject(html: String, marker: String): String? {
        val startMarker = html.indexOf(marker)
        if (startMarker < 0) return null
        val start = html.indexOf('{', startMarker + marker.length)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return html.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.readRuns(): String? =
        text("simpleText") ?: arr("runs")?.filterIsInstance<JsonObject>()?.mapNotNull { it.text("text") }?.joinToString("")?.takeIf { it.isNotBlank() }
}
