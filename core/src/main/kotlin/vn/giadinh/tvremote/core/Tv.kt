package vn.giadinh.tvremote.core

data class Volume(val level: Int, val muted: Boolean)
data class TvInput(val id: String, val label: String)

/** Loai tivi, quyet dinh cach noi chuyen. */
enum class TvBrand { Lg, Android }

/** Cac thao tac cap cao tren mot tivi da ghep doi, khong phu thuoc hang. */
interface Tv {
    val isOpen: Boolean

    /** null la tivi khong bao am luong (vi du dang phat qua loa ngoai). */
    suspend fun volume(): Volume?
    suspend fun setVolume(level: Int)
    suspend fun changeVolume(delta: Int)
    suspend fun setMute(on: Boolean)
    suspend fun apps(): List<TvApp>
    suspend fun inputs(): List<TvInput>
    suspend fun launch(appId: String)
    suspend fun launchYouTubeVideo(videoId: String)
    suspend fun openUrl(url: String)
    suspend fun insertText(text: String)
    suspend fun deleteCharacters(count: Int = 1)
    suspend fun sendEnterKey()
    suspend fun switchInput(id: String)
    suspend fun press(button: String)
    suspend fun macs(): List<String>
    suspend fun powerOff()

    /** Bat man hinh khi tivi dang cho nhung van noi duoc qua mang. */
    suspend fun powerOn()
    suspend fun isOn(): Boolean
    fun close()
}

internal val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
