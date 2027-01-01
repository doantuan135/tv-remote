package vn.giadinh.tvremote.core

data class TvApp(val id: String, val title: String)

private val YOUTUBE = listOf("youtube", "yutup", "diutup", "dutup", "iutup", "utube")
private val NETFLIX = listOf("netflix", "netflic", "netphlix", "netfic")
private val VTVGO = listOf("vtvgo", "vtv", "vtvgio")
private val VIEON = listOf("vieon", "vieong", "vion")

// Moi app co mot ma tren LG va mot ma tren Android TV.
private val ALIASES = mapOf(
    "youtube.leanback.v4" to YOUTUBE,
    "com.google.android.youtube.tv" to YOUTUBE,
    "netflix" to NETFLIX,
    "com.netflix.ninja" to NETFLIX,
    "com.vtvgotv.app" to VTVGO,
    "vn.vtv.vtvgotv" to VTVGO,
    "com.viettel.media.tv360" to listOf("tv360"),
    "com.viettel.tv360" to listOf("tv360"),
    "vieplay.vn" to VIEON,
    "vieon.phim.tv" to VIEON,
    "net.fptplay.ottbox" to listOf("fptplay", "fpt"),
    "com.webos.app.livetv" to listOf("truyenhinh", "tivi", "livetv"),
    "com.webos.app.browser" to listOf("trinhduyet", "web"),
)

object AppMatcher {
    /** Khop chinh xac truoc, roi khop mot phan ten; khong thay thi tra ve null. */
    fun find(query: String, apps: List<TvApp>): TvApp? {
        val wanted = compact(query)
        if (wanted.isEmpty()) return null
        return apps.firstOrNull { wanted in ALIASES[it.id].orEmpty() || compact(it.title) == wanted }
            ?: wanted.takeIf { it.length >= 4 }?.let { w -> apps.firstOrNull { w in compact(it.title) } }
    }

    private fun compact(text: String) = normalizeVietnamese(text).replace(" ", "")
}
