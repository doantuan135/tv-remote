package vn.giadinh.tvremote.core

data class TvApp(val id: String, val title: String)

private val ALIASES = mapOf(
    "youtube.leanback.v4" to listOf("youtube", "yutup", "diutup", "dutup", "iutup", "utube"),
    "netflix" to listOf("netflix", "netflic", "netphlix", "netfic"),
    "com.vtvgotv.app" to listOf("vtvgo", "vtv", "vtvgio"),
    "com.viettel.media.tv360" to listOf("tv360"),
    "vieplay.vn" to listOf("vieon", "vieong", "vion"),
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
