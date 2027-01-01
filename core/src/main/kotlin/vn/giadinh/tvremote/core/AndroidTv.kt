package vn.giadinh.tvremote.core

import java.io.IOException
import java.text.Normalizer
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Ma phim chuan cua Android (android.view.KeyEvent).
private const val KEY_HOME = 3
private const val KEY_BACK = 4
private const val KEY_UP = 19
private const val KEY_DOWN = 20
private const val KEY_LEFT = 21
private const val KEY_RIGHT = 22
private const val KEY_OK = 23
private const val KEY_POWER = 26
private const val KEY_VOLUME_UP = 24
private const val KEY_VOLUME_DOWN = 25
private const val KEY_ENTER = 66
private const val KEY_DELETE = 67
private const val KEY_PLAY = 126
private const val KEY_PAUSE = 127
private const val KEY_MUTE = 164
private const val KEY_CHANNEL_UP = 166
private const val KEY_CHANNEL_DOWN = 167
private const val KEY_SETTINGS = 176
private const val KEY_SOURCE = 178

private const val VOLUME_WAIT_MS = 1_000L
private const val POWER_WAIT_MS = 6_000L
private const val KEY_GAP_MS = 60L

/** Khong mo duoc link thi dich vu tren tivi cat ket noi, thuong trong vai tram mili giay. */
private const val LINK_SETTLE_MS = 700L

/** Tivi ping 5 giay mot lan; im lau hon the nay thi ket noi co the da chet. */
private const val STALE_AFTER_MS = 8_000L
private const val MAX_VOLUME_STEPS = 100
private const val MAX_DELETE = 50
private const val APP_WAIT_MS = 4_000L
private const val YOUTUBE_PACKAGE = "com.google.android.youtube.tv"

/** Nut tren app (ten theo LG) sang ma phim Android. */
private val BUTTONS = mapOf(
    "UP" to KEY_UP, "DOWN" to KEY_DOWN, "LEFT" to KEY_LEFT, "RIGHT" to KEY_RIGHT, "ENTER" to KEY_OK,
    "BACK" to KEY_BACK, "HOME" to KEY_HOME, "MENU" to KEY_SETTINGS, "PLAY" to KEY_PLAY, "PAUSE" to KEY_PAUSE,
    "CHANNELUP" to KEY_CHANNEL_UP, "CHANNELDOWN" to KEY_CHANNEL_DOWN,
)

/** Giao thuc khong cho hoi tivi cai gi, nen dung danh sach app pho bien (ma lay tu Google Play). */
val ANDROID_APPS = listOf(
    TvApp("com.google.android.youtube.tv", "YouTube"),
    TvApp("com.netflix.ninja", "Netflix"),
    TvApp("vn.vtv.vtvgotv", "VTVGo"),
    TvApp("com.viettel.tv360", "TV360"),
    TvApp("vieon.phim.tv", "VieON"),
    TvApp("net.fptplay.ottbox", "FPT Play"),
)

const val SOURCE_MENU = "SOURCE_MENU"

/** Link mo thang app, theo tai lieu tich hop Android TV Remote cua Home Assistant. */
private val APP_LINKS = mapOf(
    "com.google.android.youtube.tv" to "vnd.youtube://",
    "com.netflix.ninja" to "netflix://",
)

/** App khong co link rieng: chi mo duoc trang cua no tren Play Store, nguoi dung bam OK de vao. */
fun opensStorePage(appId: String) = "://" !in appId && appId !in APP_LINKS

/** Tivi Android TV / Google TV. */
class AndroidTv(private val connection: AndroidTvConnection, private val staleAfterMs: Long = STALE_AFTER_MS) : Tv {
    override val isOpen get() = connection.isOpen

    private suspend fun tap(code: Int) = withContext(Dispatchers.IO) { connection.sendKey(code) }

    /** Tivi tu gui muc am luong; max = 0 la am thanh do thiet bi khac quan ly. */
    private suspend fun reportedVolume(): AndroidVolume? {
        val report = withTimeoutOrNull(VOLUME_WAIT_MS) { connection.volume.first { it != null } }
        return report?.takeIf { it.max > 0 }
    }

    private suspend fun awaitVolume(isDone: (AndroidVolume) -> Boolean): AndroidVolume? =
        withTimeoutOrNull(VOLUME_WAIT_MS) { connection.volume.first { it != null && isDone(it) } }

    override suspend fun volume(): Volume? = reportedVolume()?.let { Volume(it.level, it.muted) }

    /** Khong co lenh dat thang muc am luong: bam tung nac va doc lai sau moi nac. */
    override suspend fun setVolume(level: Int) {
        var now = reportedVolume()
            ?: throw IOException("Tivi không báo âm lượng nên chỉ tăng giảm được, không đặt được mức cụ thể")
        val target = level.coerceIn(0, now.max)
        repeat(MAX_VOLUME_STEPS) {
            if (now.level == target) return
            val before = now.level
            tap(if (before < target) KEY_VOLUME_UP else KEY_VOLUME_DOWN)
            now = awaitVolume { it.level != before } ?: return
            // Tivi nhay nhieu nac mot lan: qua dich thi dung, khong bam qua lai.
            if ((before < target) != (now.level < target)) return
        }
    }

    override suspend fun changeVolume(delta: Int) {
        val start = reportedVolume()
        repeat(abs(delta).coerceAtMost(MAX_VOLUME_STEPS)) {
            tap(if (delta > 0) KEY_VOLUME_UP else KEY_VOLUME_DOWN)
            delay(KEY_GAP_MS)
        }
        if (start == null) return
        val target = (start.level + delta).coerceIn(0, start.max)
        awaitVolume { it.level == target }
    }

    /** Nut tat tieng la nut dao trang thai, nen chi bam khi dang khac y muon. */
    override suspend fun setMute(on: Boolean) {
        // Loa ngoai (max = 0) van bao trang thai tat tieng, nen doc tu bao cao tho.
        val report = withTimeoutOrNull(VOLUME_WAIT_MS) { connection.volume.first { it != null } }
        if (report?.muted == on) return
        tap(KEY_MUTE)
        awaitVolume { it.muted == on }
    }

    override suspend fun apps(): List<TvApp> = ANDROID_APPS

    override suspend fun inputs(): List<TvInput> = listOf(TvInput(SOURCE_MENU, "Chọn nguồn vào"))

    override suspend fun switchInput(id: String) {
        if (id != SOURCE_MENU) throw IOException("Tivi Android không cho chọn thẳng cổng. Hãy bấm “Chọn nguồn vào”.")
        tap(KEY_SOURCE)
    }

    private suspend fun openLink(link: String) {
        withContext(Dispatchers.IO) { connection.sendLink(link) }
        delay(LINK_SETTLE_MS)
        if (!connection.isOpen) throw IOException("Tivi không mở được. Có thể ứng dụng chưa được cài.")
    }

    // Khong dung market://launch: Play Store hien khong nhan lenh nay voi nhieu app.
    override suspend fun launch(appId: String) =
        openLink(if ("://" in appId) appId else APP_LINKS[appId] ?: "market://details?id=$appId")

    /**
     * Link web la cach chinh thuc de phat mot video, nhung chi chay khi tivi cho YouTube nhan link web.
     * Neu tivi khong chuyen sang YouTube thi gui lai bang link rieng cua YouTube. Link rieng phai
     * co du tham so v: dang "vnd.youtube:<ma>" lam YouTube tren tivi bi vang.
     */
    override suspend fun launchYouTubeVideo(videoId: String) {
        require(YOUTUBE_ID.matches(videoId)) { "Mã video YouTube không hợp lệ" }
        val address = "www.youtube.com/watch?v=$videoId"
        val front = connection.currentApp.value
        val works = connection.webLinkWorks
        // Chua biet ma YouTube dang mo san thi khong kiem duoc link web co toi noi, dung luon link rieng.
        if (works == false || (works == null && front == YOUTUBE_PACKAGE)) return openLink("vnd.youtube://$address")
        openLink("https://$address")
        // Tivi khong bao app dang mo thi khong biet duoc, giu nguyen link dau.
        if (works == true || front == null) return
        val isShown = withTimeoutOrNull(APP_WAIT_MS) { connection.currentApp.first { it == YOUTUBE_PACKAGE } } != null
        connection.webLinkWorks = isShown
        if (!isShown) openLink("vnd.youtube://$address")
    }

    override suspend fun openUrl(url: String): Unit =
        throw IOException("Tivi này không chiếu qua trình duyệt được. Hãy dùng Truyền màn hình có sẵn của điện thoại.")

    override suspend fun insertText(text: String) = withContext(Dispatchers.IO) {
        connection.sendText(Normalizer.normalize(text, Normalizer.Form.NFC))
    }

    override suspend fun deleteCharacters(count: Int) {
        repeat(count.coerceIn(1, MAX_DELETE)) { tap(KEY_DELETE) }
    }

    override suspend fun sendEnterKey() = tap(KEY_ENTER)

    override suspend fun press(button: String) = tap(BUTTONS[button] ?: throw IOException("Tivi này không có phím đó"))

    override suspend fun macs(): List<String> = emptyList()

    /**
     * Phim nguon la nut dao trang thai (dich vu tren tivi bo qua phim ngu/thuc rieng),
     * nen chi bam khi tivi dang khac y muon va cho tivi xac nhan. Khong xac nhan thi
     * bo ket noi de lan sau doc lai trang thai that, tranh bam lan hai lam dao nguoc.
     */
    private suspend fun switchPower(on: Boolean) {
        if (isOn() == on) return
        tap(KEY_POWER)
        if (withTimeoutOrNull(POWER_WAIT_MS) { connection.isPowered.first { it == on } } != null) return
        connection.close()
        throw IOException(if (on) "Tivi không phản hồi lệnh bật" else "Tivi không phản hồi lệnh tắt")
    }

    override suspend fun powerOff() = switchPower(false)

    override suspend fun powerOn() = switchPower(true)

    override suspend fun isOn(): Boolean {
        if (!connection.isOpen || connection.quietMs > staleAfterMs) throw IOException("Mất kết nối với tivi")
        return connection.isPowered.value ?: true
    }

    override fun close() = connection.close()
}
