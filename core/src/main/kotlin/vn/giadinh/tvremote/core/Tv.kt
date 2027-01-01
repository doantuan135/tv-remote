package vn.giadinh.tvremote.core

import java.io.IOException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class Volume(val level: Int, val muted: Boolean)
data class TvInput(val id: String, val label: String)

/** Cac thao tac cap cao tren mot ket noi da dang ky. */
class Tv(private val connection: TvConnection) {
    val isOpen get() = connection.isOpen

    suspend fun volume(): Volume {
        val reply = connection.request("audio/getVolume")
        // Ban webOS moi boc trong "volumeStatus".
        val status = reply["volumeStatus"] as? JsonObject ?: reply
        val muted = status.text("muted") ?: status.text("muteStatus")
        return Volume(status.text("volume")?.toIntOrNull() ?: throw IOException("Tivi không báo âm lượng"), muted == "true")
    }

    suspend fun setVolume(level: Int) { connection.request("audio/setVolume", buildJsonObject { put("volume", level.coerceIn(0, 100)) }) }
    suspend fun setMute(on: Boolean) { connection.request("audio/setMute", buildJsonObject { put("mute", on) }) }

    suspend fun apps(): List<TvApp> = connection.request("com.webos.applicationManager/listLaunchPoints")
        .objects("launchPoints").mapNotNull { app -> app.text("id")?.let { TvApp(it, app.text("title") ?: it) } }

    suspend fun inputs(): List<TvInput> = connection.request("tv/getExternalInputList")
        .objects("devices").mapNotNull { d -> d.text("id")?.let { TvInput(it, d.text("label") ?: it) } }

    suspend fun launch(appId: String) { connection.request("system.launcher/launch", buildJsonObject { put("id", appId) }) }

    /** Mo mot trang web tren trinh duyet cua tivi LG. */
    suspend fun openUrl(url: String) {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Địa chỉ web không hợp lệ" }
        connection.request("system.launcher/open", buildJsonObject { put("target", url) })
    }

    /** Mo thang mot video tren app YouTube cua tivi bang contentId 11 ky tu. */
    suspend fun launchYouTubeVideo(videoId: String) {
        require(YOUTUBE_ID.matches(videoId)) { "Mã video YouTube không hợp lệ" }
        connection.request(
            "system.launcher/launch",
            buildJsonObject {
                put("id", YOUTUBE_APP_ID)
                put("contentId", videoId)
            },
        )
    }

    suspend fun insertText(text: String, replace: Boolean = false) {
        connection.request("com.webos.service.ime/insertText", buildJsonObject {
            put("text", text)
            put("replace", if (replace) 1 else 0)
        })
    }

    suspend fun deleteCharacters(count: Int = 1) {
        connection.request("com.webos.service.ime/deleteCharacters", buildJsonObject {
            put("count", count.coerceAtLeast(1))
        })
    }

    suspend fun sendEnterKey() { connection.request("com.webos.service.ime/sendEnterKey") }

    suspend fun switchInput(id: String) { connection.request("tv/switchInput", buildJsonObject { put("inputId", id) }) }
    suspend fun press(button: String) = connection.press(button)

    suspend fun macs(): List<String> {
        val info = connection.request("com.webos.service.connectionmanager/getinfo")
        return listOf("wifiInfo", "wiredInfo").mapNotNull { (info[it] as? JsonObject)?.text("macAddress")?.takeIf(MAC::matches) }
    }

    /** Tren mot so may, goi turnOff luc dang cho lai bat may len, nen phai hoi trang thai truoc. */
    suspend fun powerOff() {
        if (!isOn()) return
        try {
            connection.request("system/turnOff")
        } catch (e: IOException) {
            // Tivi co the ngat ket noi truoc khi kip tra loi: nhu vay la da tat.
            if (e is TvRefusedException || connection.isOpen) throw e
        }
    }

    /** Tivi doi cu khong co lenh hoi nguon thi coi nhu dang bat. */
    suspend fun isOn(): Boolean = try {
        connection.request("com.webos.service.tvpower/power/getPowerState").text("state") !in STANDBY_STATES
    } catch (_: TvRefusedException) {
        true
    }

    fun close() = connection.close()

    private fun JsonObject.objects(name: String) = (this[name] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    private companion object {
        const val YOUTUBE_APP_ID = "youtube.leanback.v4"
        val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
        val MAC = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
        val STANDBY_STATES = setOf("Suspend", "Active Standby", "Power Off")
    }
}
