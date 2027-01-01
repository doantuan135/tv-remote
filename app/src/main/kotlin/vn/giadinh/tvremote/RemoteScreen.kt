package vn.giadinh.tvremote

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.util.Date
import vn.giadinh.tvremote.core.Command

private val FAVOURITES = listOf(
    "youtube.leanback.v4" to "YouTube", "netflix" to "Netflix", "com.vtvgotv.app" to "VTVGo",
    "com.viettel.media.tv360" to "TV360", "vieplay.vn" to "VieON", "com.webos.app.livetv" to "Truyền hình",
)

@Composable
fun RemoteScreen(
    state: RemoteState,
    castState: CastState,
    model: RemoteViewModel,
    onMic: () -> Unit,
    onToggleCast: () -> Unit,
    onReopenCast: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    var keyboardOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); model.clearMessage() }
    }
    val haptics = LocalHapticFeedback.current
    val run = { command: Command ->
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        model.run(command)
    }
    Scaffold(
        topBar = { TopBar(state, castState, model, run, onToggleCast) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { MicBar(onMic, onKeyboard = { keyboardOpen = true }, onYouTube = model::openYouTubeSheet) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.busy || state.checkingUpdate || castState is CastState.Starting) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.availableUpdate?.let { release -> UpdateBanner(release.version, model::openUpdateDialog) }
            if (castState is CastState.Casting || castState is CastState.Starting) {
                CastBanner(isStarting = castState is CastState.Starting, onReopen = onReopenCast, onStop = onToggleCast)
            }
            Pad(state, run)
            NavigationKeys(state.volume?.muted == true, run)
            Shortcuts(state, run)
            TimerKeys(state, run)
        }
    }
    if (keyboardOpen) KeyboardSheet(onDismiss = { keyboardOpen = false }, model = model)
    if (state.youtubeSheetOpen) YouTubeSheet(state, onDismiss = model::closeYouTubeSheet, model = model)
    if (state.updateDialogOpen && state.availableUpdate != null) {
        UpdateDialog(state.currentVersion, state.availableUpdate, state.downloadProgress, model::installUpdate, model::dismissUpdateDialog)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    state: RemoteState,
    castState: CastState,
    model: RemoteViewModel,
    run: (Command) -> Unit,
    onToggleCast: () -> Unit,
) = TopAppBar(
    title = {
        Column {
            Text("Tivi nhà")
            val status = when (state.link) {
                Link.Connecting -> "Đang kết nối…"
                Link.Online -> "Đã kết nối"
                Link.Offline -> "Chưa kết nối"
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    },
    actions = {
        if (state.link == Link.Offline) TextButton(model::refresh) { Text("Thử lại") }
        CastKey(castState is CastState.Casting || castState is CastState.Starting, onToggleCast)
        Spacer(Modifier.width(6.dp))
        PowerKey(state, run)
        MoreMenu(state.currentVersion, { model.checkForUpdate(manual = true) }, model::forgetTv)
    },
)

@Composable
private fun CastKey(isCasting: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val btnColors = if (isCasting) {
        IconButtonDefaults.filledIconButtonColors(colors.primaryContainer, colors.onPrimaryContainer)
    } else {
        IconButtonDefaults.filledTonalIconButtonColors()
    }
    FilledIconButton(onClick = onToggle, modifier = Modifier.size(48.dp), colors = btnColors) {
        Icon(painterResource(R.drawable.ic_cast), if (isCasting) "Dừng chiếu màn hình" else "Chiếu màn hình lên tivi")
    }
}

@Composable
private fun CastBanner(isStarting: Boolean, onReopen: () -> Unit, onStop: () -> Unit) = Card(
    Modifier.fillMaxWidth(),
    MaterialTheme.shapes.extraLarge,
    CardDefaults.cardColors(MaterialTheme.colorScheme.tertiaryContainer),
) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (isStarting) "Đang bắt đầu chiếu màn hình…" else "Đang chiếu màn hình lên tivi",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Text(
            "Chiếu hình trực tiếp qua trình duyệt TV (không kèm âm thanh).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isStarting) FilledTonalButton(onReopen) { Text("Mở lại trên TV") }
            Button(onStop) { Text("Dừng chiếu") }
        }
    }
}

@Composable
private fun UpdateBanner(version: String, onOpen: () -> Unit) = Card(
    Modifier.fillMaxWidth(),
    MaterialTheme.shapes.extraLarge,
    CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Có bản cập nhật mới v$version", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("Chạm để tải và cài đặt ngay", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Button(onOpen) { Text("Cập nhật") }
    }
}

@Composable
private fun PowerKey(state: RemoteState, run: (Command) -> Unit) {
    val isOnline = state.link == Link.Online
    val colors = MaterialTheme.colorScheme
    FilledIconButton(
        onClick = { run(if (isOnline) Command.PowerOff else Command.PowerOn) },
        modifier = Modifier.size(48.dp),
        enabled = !state.busy && state.link != Link.Connecting,
        colors = if (isOnline) IconButtonDefaults.filledIconButtonColors(colors.errorContainer, colors.onErrorContainer)
        else IconButtonDefaults.filledIconButtonColors(),
    ) { Icon(painterResource(R.drawable.ic_power), if (isOnline) "Tắt tivi" else "Bật tivi") }
}

@Composable
private fun MoreMenu(currentVersion: String, onCheckUpdate: () -> Unit, onForget: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    var isAsking by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }) { Icon(painterResource(R.drawable.ic_more), "Tùy chọn khác") }
        DropdownMenu(isOpen, { isOpen = false }) {
            DropdownMenuItem({ Text("Kiểm tra cập nhật (v$currentVersion)") }, { isOpen = false; onCheckUpdate() })
            DropdownMenuItem({ Text("Ghép lại với tivi khác") }, { isOpen = false; isAsking = true })
        }
    }
    if (!isAsking) return
    AlertDialog(
        onDismissRequest = { isAsking = false },
        title = { Text("Quên tivi này?") },
        text = { Text("Bạn sẽ phải ghép đôi lại, và hẹn giờ tắt cũng bị bỏ.") },
        confirmButton = { TextButton({ isAsking = false; onForget() }) { Text("Quên tivi") } },
        dismissButton = { TextButton({ isAsking = false }) { Text("Giữ lại") } },
    )
}

@Composable
private fun Pad(state: RemoteState, run: (Command) -> Unit) = Row(
    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
) {
    Rocker("Âm lượng", state.volume?.level?.toString(), R.drawable.ic_add, R.drawable.ic_remove,
        { run(Command.ChangeVolume(1)) }, { run(Command.ChangeVolume(-1)) })
    Surface(Modifier.size(208.dp), CircleShape, MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box {
            Arrow("Lên", R.drawable.ic_up, "UP", Modifier.align(Alignment.TopCenter), run)
            Arrow("Xuống", R.drawable.ic_down, "DOWN", Modifier.align(Alignment.BottomCenter), run)
            Arrow("Trái", R.drawable.ic_left, "LEFT", Modifier.align(Alignment.CenterStart), run)
            Arrow("Phải", R.drawable.ic_right, "RIGHT", Modifier.align(Alignment.CenterEnd), run)
            FilledIconButton({ run(Command.Press("ENTER")) }, Modifier.size(80.dp).align(Alignment.Center)) {
                Text("OK", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    Rocker("Kênh", null, R.drawable.ic_up, R.drawable.ic_down, { run(Command.Press("CHANNELUP")) }, { run(Command.Press("CHANNELDOWN")) })
}

@Composable
private fun Arrow(label: String, @DrawableRes icon: Int, button: String, modifier: Modifier, run: (Command) -> Unit) =
    IconButton({ run(Command.Press(button)) }, modifier.size(64.dp)) { Icon(painterResource(icon), label, Modifier.size(32.dp)) }

@Composable
private fun Rocker(name: String, value: String?, @DrawableRes up: Int, @DrawableRes down: Int, onUp: () -> Unit, onDown: () -> Unit) =
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onUp, Modifier.size(64.dp)) { Icon(painterResource(up), "Tăng $name") }
            Column(Modifier.height(56.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                if (value != null) Text(value, style = MaterialTheme.typography.titleLarge)
                Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            IconButton(onDown, Modifier.size(64.dp)) { Icon(painterResource(down), "Giảm $name") }
        }
    }

@Composable
private fun NavigationKeys(isMuted: Boolean, run: (Command) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    listOf(
        Triple(R.drawable.ic_back, "Quay lại", "BACK"), Triple(R.drawable.ic_home, "Trang chủ", "HOME"),
        Triple(R.drawable.ic_tune, "Cài đặt nhanh", "MENU"), Triple(R.drawable.ic_play, "Phát", "PLAY"),
        Triple(R.drawable.ic_pause, "Tạm dừng", "PAUSE"),
    ).forEach { (icon, label, button) ->
        FilledTonalIconButton({ run(Command.Press(button)) }, Modifier.size(48.dp)) { Icon(painterResource(icon), label) }
    }
    val colors = if (isMuted) IconButtonDefaults.filledIconButtonColors() else IconButtonDefaults.filledTonalIconButtonColors()
    FilledIconButton({ run(Command.Mute(!isMuted)) }, Modifier.size(48.dp), colors = colors) {
        Icon(painterResource(R.drawable.ic_mute), if (isMuted) "Bật tiếng" else "Tắt tiếng")
    }
}

@Composable
private fun Shortcuts(state: RemoteState, run: (Command) -> Unit) {
    val installed = state.apps.map { it.id }.toSet()
    val apps = FAVOURITES.filter { it.first in installed }.map { (_, name) -> name to Command.Launch(name) }
    if (apps.isNotEmpty()) Group("Mở nhanh") { Keys(apps, run) }
    if (state.inputs.isNotEmpty()) Group("Ngõ vào") { Keys(state.inputs.map { it.label to Command.SwitchInput(it.id) }, run) }
}

@Composable
private fun TimerKeys(state: RemoteState, run: (Command) -> Unit) = Group("Hẹn giờ tắt") {
    if (state.sleepAt > System.currentTimeMillis()) {
        val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(state.sleepAt))
        Text("Tắt tivi lúc $time. Điện thoại cần ở trong Wi-Fi nhà lúc đó.", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton({ run(Command.CancelTimer) }) { Text("Bỏ hẹn giờ") }
    } else {
        Keys(listOf(30, 60, 90, 120).map { "$it phút" to Command.SleepTimer(it) }, run)
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) = Card(
    Modifier.fillMaxWidth(), MaterialTheme.shapes.extraLarge, CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Keys(items: List<Pair<String, Command>>, run: (Command) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items.forEach { (label, command) -> FilledTonalButton({ run(command) }) { Text(label) } }
}

@Composable
private fun MicBar(onMic: () -> Unit, onKeyboard: () -> Unit, onYouTube: () -> Unit) = Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onMic, Modifier.weight(1f).height(56.dp)) {
                Icon(painterResource(R.drawable.ic_mic), null)
                Spacer(Modifier.width(10.dp))
                Text("Nói với tivi", style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalIconButton(onKeyboard, Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_keyboard), "Bàn phím tivi")
            }
            FilledTonalIconButton(onYouTube, Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.ic_search), "Tìm YouTube")
            }
        }
        Text(
            "“Tìm nhạc bolero trên YouTube” · “Âm lượng 15” · “Tắt tivi sau 30 phút”",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
