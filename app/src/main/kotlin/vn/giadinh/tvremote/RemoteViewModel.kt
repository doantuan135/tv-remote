package vn.giadinh.tvremote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.giadinh.tvremote.core.AppMatcher
import vn.giadinh.tvremote.core.AppRelease
import vn.giadinh.tvremote.core.Command
import vn.giadinh.tvremote.core.CommandParser
import vn.giadinh.tvremote.core.Network
import vn.giadinh.tvremote.core.Tv
import vn.giadinh.tvremote.core.TvApp
import vn.giadinh.tvremote.core.TvInput
import vn.giadinh.tvremote.core.Volume
import vn.giadinh.tvremote.core.YouTubeSearch
import vn.giadinh.tvremote.core.YouTubeVideo

enum class Link { Connecting, Online, Offline }
enum class CastAction { Start, Stop }

data class RemoteState(
    val paired: Boolean,
    val link: Link = Link.Connecting,
    val volume: Volume? = null,
    val apps: List<TvApp> = emptyList(),
    val inputs: List<TvInput> = emptyList(),
    val sleepAt: Long = 0,
    val message: String? = null,
    val busy: Boolean = false,
    val foundHosts: List<String> = emptyList(),
    val youtubeSheetOpen: Boolean = false,
    val youtubeQuery: String = "",
    val youtubeLoading: Boolean = false,
    val youtubeResults: List<YouTubeVideo> = emptyList(),
    val playingVideoId: String? = null,
    val currentVersion: String = "",
    val availableUpdate: AppRelease? = null,
    val updateDialogOpen: Boolean = false,
    val checkingUpdate: Boolean = false,
    val downloadProgress: Float? = null,
    val pendingCastAction: CastAction? = null,
    val palette: SeedPalette = SeedPalette.Purple,
)

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as RemoteApp
    private val _state = MutableStateFlow(
        RemoteState(
            paired = app.store.saved != null,
            sleepAt = app.store.sleepAt,
            currentVersion = app.updater.currentVersion,
            palette = app.store.palette,
        ),
    )
    val state = _state.asStateFlow()
    private var refreshJob: Job? = null
    private var youtubeJob: Job? = null
    private var updateJob: Job? = null
    private var checkedUpdateOnce = false

    fun onStart() {
        _state.update { it.copy(sleepAt = app.store.sleepAt, message = app.store.sleepError ?: it.message) }
        app.store.sleepError = null
        if (_state.value.paired) refresh()
        if (!checkedUpdateOnce) {
            checkedUpdateOnce = true
            checkForUpdate(manual = false)
        }
    }

    /** Roi app thi nha ket noi, tru khi con dang ghep doi (nguoi dung co the nhin sang tivi). */
    fun onStop() {
        if (!_state.value.busy) viewModelScope.launch { app.session.disconnect() }
    }

    fun refresh() {
        refreshJob?.cancel()
        _state.update { it.copy(link = Link.Connecting) }
        refreshJob = launchReporting { withTv { loadDetails(it) } }
    }

    private suspend fun loadDetails(tv: Tv) {
        if (!tv.isOn()) return _state.update { it.copy(link = Link.Offline, message = "Tivi đang tắt") }
        val volume = tv.volume()
        val apps = tv.apps()
        val inputs = tv.inputs()
        _state.update { it.copy(volume = volume, apps = apps, inputs = inputs) }
    }

    fun findTv() = launchReporting {
        whileBusy("Đang tìm tivi trong Wi-Fi nhà…") {
            val hosts = app.session.scan()
            _state.update { it.copy(foundHosts = hosts, message = if (hosts.isEmpty()) "Không thấy tivi. Hãy bật tivi và kiểm tra cùng Wi-Fi." else null) }
        }
    }

    fun pair(host: String) {
        val address = host.trim()
        if (!Network.isPrivateIpv4(address)) return say("Địa chỉ phải có dạng 192.168.x.x")
        launchReporting {
            whileBusy("Đang nối tới $address…") {
                app.session.pair(address) { say("Nhìn lên tivi và chọn Đồng ý") }
                _state.update { it.copy(paired = true, foundHosts = emptyList(), message = "Đã ghép đôi xong") }
            }
            refresh()
        }
    }

    fun forgetTv() {
        refreshJob?.cancel()
        youtubeJob?.cancel()
        cancelTimer()
        viewModelScope.launch {
            app.session.forget()
            _state.value = RemoteState(
                paired = false,
                currentVersion = app.updater.currentVersion,
                availableUpdate = _state.value.availableUpdate,
                palette = app.store.palette,
            )
        }
    }

    fun selectPalette(palette: SeedPalette) {
        app.store.palette = palette
        _state.update { it.copy(palette = palette) }
    }

    fun onSpeech(candidates: List<String>) {
        val apps = _state.value.apps
        val command = CommandParser.parseBest(candidates) { AppMatcher.find(it, apps) != null }
        if (command == Command.Unknown) say("Chưa hiểu: “${candidates.firstOrNull().orEmpty()}”") else run(command)
    }

    fun run(command: Command) {
        when (command) {
            Command.Unknown -> Unit
            Command.PowerOn -> turnOn()
            Command.CancelTimer -> cancelTimer()
            is Command.SleepTimer -> startTimer(command.minutes)
            is Command.SearchYouTube -> searchYouTube(command.query, command.autoPlay)
            is Command.TypeText -> sendText(command.text, command.submit)
            Command.StartCast -> _state.update { it.copy(pendingCastAction = CastAction.Start) }
            Command.StopCast -> _state.update { it.copy(pendingCastAction = CastAction.Stop) }
            else -> launchReporting { withTv { execute(it, command) } }
        }
    }

    fun consumeCastAction() = _state.update { it.copy(pendingCastAction = null) }

    fun openYouTubeSheet() = _state.update { it.copy(youtubeSheetOpen = true) }

    fun closeYouTubeSheet() {
        youtubeJob?.cancel()
        _state.update { it.copy(youtubeSheetOpen = false, youtubeLoading = false) }
    }

    fun searchYouTube(query: String, autoPlay: Boolean = false) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return openYouTubeSheet()
        youtubeJob?.cancel()
        _state.update { it.copy(youtubeSheetOpen = true, youtubeQuery = trimmed, youtubeLoading = true, playingVideoId = null) }
        youtubeJob = viewModelScope.launch {
            try {
                val results = YouTubeSearch.search(trimmed)
                _state.update { it.copy(youtubeResults = results, youtubeLoading = false) }
                when {
                    results.isEmpty() -> say("Không tìm thấy video nào cho “$trimmed”")
                    autoPlay -> playYouTube(results.first())
                }
            } catch (e: IOException) {
                _state.update { it.copy(youtubeLoading = false, message = e.message ?: "Không tìm được trên YouTube") }
            }
        }
    }

    fun playYouTube(video: YouTubeVideo) = launchReporting {
        withTv { tv ->
            tv.launchYouTubeVideo(video.id)
            _state.update { it.copy(playingVideoId = video.id, message = "Đang mở: ${video.title}") }
        }
    }

    fun sendText(text: String, submit: Boolean) {
        if (text.isEmpty() && !submit) return
        launchReporting {
            withTv { tv ->
                if (text.isNotEmpty()) tv.insertText(text)
                if (submit) tv.sendEnterKey()
                say(if (submit) "Đã gửi lên tivi" else "Đã nhập chữ lên tivi")
            }
        }
    }

    fun deleteTvChars(count: Int = 1) = launchReporting { withTv { it.deleteCharacters(count) } }
    fun sendTvEnter() = launchReporting { withTv { it.sendEnterKey() } }

    fun checkForUpdate(manual: Boolean) {
        if (_state.value.downloadProgress != null) return
        updateJob?.cancel()
        if (manual) _state.update { it.copy(checkingUpdate = true) }
        updateJob = viewModelScope.launch {
            try {
                val release = app.updater.check()
                _state.update {
                    it.copy(
                        checkingUpdate = false,
                        availableUpdate = release,
                        updateDialogOpen = if (manual && release != null) true else it.updateDialogOpen,
                        message = if (manual && release == null) "Đang dùng bản mới nhất (v${app.updater.currentVersion})" else it.message,
                    )
                }
            } catch (e: IOException) {
                _state.update {
                    it.copy(
                        checkingUpdate = false,
                        message = if (manual) (e.message ?: "Không kiểm tra được cập nhật") else it.message,
                    )
                }
            }
        }
    }

    fun openUpdateDialog() = _state.update { it.copy(updateDialogOpen = it.availableUpdate != null) }

    fun dismissUpdateDialog() {
        if (_state.value.downloadProgress != null) updateJob?.cancel()
        _state.update { it.copy(updateDialogOpen = false, downloadProgress = null) }
    }

    fun installUpdate() {
        val release = _state.value.availableUpdate ?: return
        if (_state.value.downloadProgress != null) return
        updateJob?.cancel()
        _state.update { it.copy(downloadProgress = 0f) }
        updateJob = viewModelScope.launch {
            try {
                val apk = app.updater.download(release) { p -> _state.update { it.copy(downloadProgress = p) } }
                val result = app.updater.install(apk)
                _state.update {
                    it.copy(
                        downloadProgress = null,
                        updateDialogOpen = result == InstallResult.NeedsPermission,
                        message = if (result == InstallResult.NeedsPermission) {
                            "Bật cho phép cài ứng dụng từ Remote Tivi rồi bấm Tải & Cài đặt lại"
                        } else null,
                    )
                }
            } catch (e: IOException) {
                _state.update { it.copy(downloadProgress = null, message = e.message ?: "Tải bản cập nhật thất bại") }
            }
        }
    }

    private suspend fun execute(tv: Tv, command: Command) {
        when (command) {
            Command.PowerOff -> {
                tv.powerOff()
                _state.update { it.copy(link = Link.Offline, message = "Đã tắt tivi") }
            }
            is Command.SetVolume -> tv.setVolume(command.level).also { showVolume(tv) }
            is Command.ChangeVolume -> tv.setVolume(tv.volume().level + command.delta).also { showVolume(tv) }
            is Command.Mute -> tv.setMute(command.on).also { showVolume(tv) }
            is Command.Press -> tv.press(command.button)
            is Command.SwitchInput -> openInput(tv, command.id)
            is Command.Launch -> openApp(tv, command.query)
            else -> Unit
        }
    }

    private suspend fun showVolume(tv: Tv) = tv.volume().let { v -> _state.update { it.copy(volume = v) } }

    private suspend fun openInput(tv: Tv, id: String) {
        val input = tv.inputs().find { it.id == id } ?: return say("Tivi không có cổng ${id.replace('_', ' ')}")
        tv.switchInput(input.id)
        say("Đã chuyển sang ${input.label}")
    }

    private suspend fun openApp(tv: Tv, query: String) {
        val target = AppMatcher.find(query, tv.apps()) ?: return say("Tivi không có ứng dụng “$query”")
        tv.launch(target.id)
        say("Đã mở ${target.title}")
    }

    private fun turnOn() = launchReporting {
        whileBusy("Đang đánh thức tivi…") { app.session.wake() }
        say("Tivi đã bật")
        refresh()
    }

    private fun startTimer(minutes: Int) {
        val at = System.currentTimeMillis() + minutes * 60_000L
        try {
            app.sleepTimer.schedule(at)
        } catch (_: SecurityException) {
            return say("Hãy cho phép app đặt báo thức trong Cài đặt của điện thoại")
        }
        _state.update { it.copy(sleepAt = at, message = "Sẽ tắt tivi sau $minutes phút") }
    }

    private fun cancelTimer() {
        app.sleepTimer.cancel()
        _state.update { it.copy(sleepAt = 0, message = "Đã bỏ hẹn giờ") }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
    fun say(text: String) = _state.update { it.copy(message = text) }

    private suspend fun withTv(block: suspend (Tv) -> Unit) = app.session.use { tv ->
        _state.update { it.copy(link = Link.Online) }
        block(tv)
    }

    private suspend fun whileBusy(text: String, block: suspend () -> Unit) {
        _state.update { it.copy(busy = true, message = text) }
        try { block() } finally { _state.update { it.copy(busy = false) } }
    }

    private fun launchReporting(block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (e: IOException) {
            val isLost = runCatching { app.session.isOnline() }.getOrDefault(false).not()
            _state.update { it.copy(link = if (isLost) Link.Offline else it.link, message = e.message ?: "Có lỗi khi nói chuyện với tivi") }
        }
    }
}
