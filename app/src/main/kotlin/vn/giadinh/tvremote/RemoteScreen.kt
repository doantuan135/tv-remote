package vn.giadinh.tvremote

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import java.util.Date
import vn.giadinh.tvremote.core.Command
import vn.giadinh.tvremote.core.TvBrand

private val FAVOURITES = listOf(
    "youtube.leanback.v4" to "YouTube", "netflix" to "Netflix", "com.vtvgotv.app" to "VTVGo",
    "com.viettel.media.tv360" to "TV360", "vieplay.vn" to "VieON", "com.webos.app.livetv" to "Truyền hình",
    // Ma tren Android TV.
    "com.google.android.youtube.tv" to "YouTube", "com.netflix.ninja" to "Netflix", "vn.vtv.vtvgotv" to "VTVGo",
    "com.viettel.tv360" to "TV360", "vieon.phim.tv" to "VieON", "net.fptplay.ottbox" to "FPT Play",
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
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { TopBar(state, castState, model, run, onToggleCast) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { MicBar(state.brand, onMic, onKeyboard = { keyboardOpen = true }, onYouTube = model::openYouTubeSheet) },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.busy || state.checkingUpdate || castState is CastState.Starting) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            PaletteChips(selected = state.palette, onSelect = model::selectPalette)
            state.availableUpdate?.let { release -> UpdateBanner(release.version, model::openUpdateDialog) }
            if (castState is CastState.Casting || castState is CastState.Starting) {
                CastBanner(isStarting = castState is CastState.Starting, onReopen = onReopenCast, onStop = onToggleCast)
            }
            ControlPadCard(state, run)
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
) {
    val colors = MaterialTheme.colorScheme
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = colors.surfaceContainer,
            titleContentColor = colors.onSurface,
            actionIconContentColor = colors.onSurfaceVariant,
        ),
        title = {
            Column {
                Text("Tivi nhà", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                val status = when (state.link) {
                    Link.Connecting -> "Đang kết nối…"
                    Link.Online -> "Đã kết nối"
                    Link.Offline -> "Chưa kết nối"
                }
                Text(status, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        },
        actions = {
            if (state.link == Link.Offline) {
                TextButton(onClick = model::refresh, shape = M3Shapes.PrimaryButton) { Text("Thử lại") }
            }
            // Chieu man hinh can trinh duyet cua tivi LG.
            if (state.brand == TvBrand.Lg) {
                CastKey(castState is CastState.Casting || castState is CastState.Starting, onToggleCast)
                Spacer(Modifier.width(6.dp))
            }
            PowerKey(state, run)
            MoreMenu(state.currentVersion, { model.checkForUpdate(manual = true) }, model::forgetTv)
        },
    )
}

@Composable
fun PaletteChips(selected: SeedPalette, onSelect: (SeedPalette) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SeedPalette.entries.forEach { palette ->
            val isSelected = palette == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(palette) },
                shape = M3Shapes.FilterChip,
                label = { Text(palette.label) },
                leadingIcon = {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(palette.swatch))
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = colors.surfaceContainer,
                    labelColor = colors.onSurfaceVariant,
                    selectedContainerColor = colors.primaryContainer,
                    selectedLabelColor = colors.onPrimaryContainer,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = colors.outlineVariant,
                    selectedBorderColor = colors.primary,
                ),
            )
        }
    }
}

@Composable
private fun CastKey(isCasting: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val btnColors = if (isCasting) {
        IconButtonDefaults.filledIconButtonColors(colors.primaryContainer, colors.onPrimaryContainer)
    } else {
        IconButtonDefaults.filledIconButtonColors(colors.surfaceContainerHigh, colors.onSurfaceVariant)
    }
    FilledIconButton(onClick = onToggle, modifier = Modifier.size(44.dp), colors = btnColors) {
        Icon(painterResource(R.drawable.ic_cast), if (isCasting) "Dừng chiếu màn hình" else "Chiếu màn hình lên tivi")
    }
}

@Composable
private fun PowerKey(state: RemoteState, run: (Command) -> Unit) {
    val isOnline = state.link == Link.Online
    val colors = MaterialTheme.colorScheme
    FilledIconButton(
        onClick = { run(if (isOnline) Command.PowerOff else Command.PowerOn) },
        modifier = Modifier.size(44.dp),
        enabled = !state.busy && state.link != Link.Connecting,
        colors = if (isOnline) {
            IconButtonDefaults.filledIconButtonColors(colors.errorContainer, colors.onErrorContainer)
        } else {
            IconButtonDefaults.filledIconButtonColors(colors.primary, colors.onPrimary)
        },
    ) { Icon(painterResource(R.drawable.ic_power), if (isOnline) "Tắt tivi" else "Bật tivi") }
}

@Composable
private fun MoreMenu(currentVersion: String, onCheckUpdate: () -> Unit, onForget: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    var isAsking by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }) { Icon(painterResource(R.drawable.ic_more), "Tùy chọn khác") }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            shape = M3Shapes.Fab,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem({ Text("Kiểm tra cập nhật (v$currentVersion)") }, { isOpen = false; onCheckUpdate() })
            DropdownMenuItem({ Text("Ghép lại với tivi khác") }, { isOpen = false; isAsking = true })
        }
    }
    if (!isAsking) return
    AlertDialog(
        onDismissRequest = { isAsking = false },
        shape = M3Shapes.Card,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Quên tivi này?", color = MaterialTheme.colorScheme.onSurface) },
        text = { Text("Bạn sẽ phải ghép đôi lại, và hẹn giờ tắt cũng bị bỏ.", color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = {
            Button(
                onClick = { isAsking = false; onForget() },
                shape = M3Shapes.PrimaryButton,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            ) { Text("Quên tivi") }
        },
        dismissButton = { TextButton({ isAsking = false }, shape = M3Shapes.PrimaryButton) { Text("Giữ lại") } },
    )
}

@Composable
private fun UpdateBanner(version: String, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = M3Shapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Có bản cập nhật mới v$version", style = MaterialTheme.typography.titleSmall, color = colors.onPrimaryContainer)
                Text("Chạm để tải và cài đặt ngay", style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
            }
            Button(
                onClick = onOpen,
                shape = M3Shapes.PrimaryButton,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            ) { Text("Cập nhật") }
        }
    }
}

@Composable
private fun CastBanner(isStarting: Boolean, onReopen: () -> Unit, onStop: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = M3Shapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (isStarting) "Đang bắt đầu chiếu màn hình…" else "Đang chiếu màn hình lên tivi",
                style = MaterialTheme.typography.titleSmall,
                color = colors.onPrimaryContainer,
            )
            Text(
                "Chiếu hình trực tiếp qua trình duyệt TV (không kèm âm thanh).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onPrimaryContainer,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isStarting) {
                    FilledTonalButton(
                        onClick = onReopen,
                        shape = M3Shapes.PrimaryButton,
                        elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    ) { Text("Mở lại trên TV") }
                }
                Button(
                    onClick = onStop,
                    shape = M3Shapes.PrimaryButton,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                ) { Text("Dừng chiếu") }
            }
        }
    }
}

@Composable
private fun ControlPadCard(state: RemoteState, run: (Command) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = M3Shapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Rocker(
                name = "Âm lượng",
                value = state.volume?.level?.toString(),
                up = R.drawable.ic_add,
                down = R.drawable.ic_remove,
                onUp = { run(Command.ChangeVolume(1)) },
                onDown = { run(Command.ChangeVolume(-1)) },
            )
            Surface(
                Modifier.size(196.dp),
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                shadowElevation = 0.dp,
            ) {
                Box {
                    Arrow("Lên", R.drawable.ic_up, "UP", Modifier.align(Alignment.TopCenter), run)
                    Arrow("Xuống", R.drawable.ic_down, "DOWN", Modifier.align(Alignment.BottomCenter), run)
                    Arrow("Trái", R.drawable.ic_left, "LEFT", Modifier.align(Alignment.CenterStart), run)
                    Arrow("Phải", R.drawable.ic_right, "RIGHT", Modifier.align(Alignment.CenterEnd), run)
                    FilledIconButton(
                        onClick = { run(Command.Press("ENTER")) },
                        modifier = Modifier.size(76.dp).align(Alignment.Center),
                        shape = M3Shapes.PrimaryButton,
                        colors = IconButtonDefaults.filledIconButtonColors(colors.primary, colors.onPrimary),
                    ) { Text("OK", style = MaterialTheme.typography.titleLarge) }
                }
            }
            Rocker(
                name = "Kênh",
                value = null,
                up = R.drawable.ic_up,
                down = R.drawable.ic_down,
                onUp = { run(Command.Press("CHANNELUP")) },
                onDown = { run(Command.Press("CHANNELDOWN")) },
            )
        }
    }
}

@Composable
private fun Arrow(label: String, @DrawableRes icon: Int, button: String, modifier: Modifier, run: (Command) -> Unit) =
    IconButton({ run(Command.Press(button)) }, modifier.size(60.dp)) {
        Icon(painterResource(icon), label, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurface)
    }

@Composable
private fun Rocker(name: String, value: String?, @DrawableRes up: Int, @DrawableRes down: Int, onUp: () -> Unit, onDown: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = M3Shapes.PrimaryButton,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.width(62.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onUp, Modifier.size(60.dp)) {
                Icon(painterResource(up), "Tăng $name", tint = colors.onPrimaryContainer)
            }
            Column(Modifier.height(52.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                if (value != null) Text(value, style = MaterialTheme.typography.titleLarge, color = colors.onPrimaryContainer)
                Text(name, style = MaterialTheme.typography.labelSmall, color = colors.onPrimaryContainer, maxLines = 1)
            }
            IconButton(onDown, Modifier.size(60.dp)) {
                Icon(painterResource(down), "Giảm $name", tint = colors.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun NavigationKeys(isMuted: Boolean, run: (Command) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        listOf(
            Triple(R.drawable.ic_back, "Quay lại", "BACK"),
            Triple(R.drawable.ic_home, "Trang chủ", "HOME"),
            Triple(R.drawable.ic_tune, "Cài đặt nhanh", "MENU"),
            Triple(R.drawable.ic_play, "Phát", "PLAY"),
            Triple(R.drawable.ic_pause, "Tạm dừng", "PAUSE"),
        ).forEach { (icon, label, button) ->
            FilledTonalIconButton(
                onClick = { run(Command.Press(button)) },
                modifier = Modifier.size(48.dp),
                shape = M3Shapes.Fab,
                colors = IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainer, colors.onSurface),
            ) { Icon(painterResource(icon), label) }
        }
        val muteColors = if (isMuted) {
            IconButtonDefaults.filledIconButtonColors(colors.primary, colors.onPrimary)
        } else {
            IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainer, colors.onSurface)
        }
        FilledIconButton(
            onClick = { run(Command.Mute(!isMuted)) },
            modifier = Modifier.size(48.dp),
            shape = M3Shapes.Fab,
            colors = muteColors,
        ) { Icon(painterResource(R.drawable.ic_mute), if (isMuted) "Bật tiếng" else "Tắt tiếng") }
    }
}

@Composable
private fun Shortcuts(state: RemoteState, run: (Command) -> Unit) {
    val installed = state.apps.map { it.id }.toSet()
    val apps = FAVOURITES.filter { it.first in installed }.map { (_, name) -> name to Command.Launch(name) }
    if (apps.isNotEmpty()) Group("Mở nhanh") { ChipKeys(apps, run) }
    if (state.inputs.isNotEmpty()) Group("Ngõ vào") { ChipKeys(state.inputs.map { it.label to Command.SwitchInput(it.id) }, run) }
}

@Composable
private fun TimerKeys(state: RemoteState, run: (Command) -> Unit) = Group("Hẹn giờ tắt") {
    if (state.sleepAt > System.currentTimeMillis()) {
        val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(state.sleepAt))
        Text(
            "Tắt tivi lúc $time. Điện thoại cần ở trong Wi-Fi nhà lúc đó.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { run(Command.CancelTimer) }, shape = M3Shapes.PrimaryButton) { Text("Bỏ hẹn giờ") }
    } else {
        ChipKeys(listOf(30, 60, 90, 120).map { "$it phút" to Command.SleepTimer(it) }, run)
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        shape = M3Shapes.Card,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipKeys(items: List<Pair<String, Command>>, run: (Command) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (label, command) ->
            FilterChip(
                selected = false,
                onClick = { run(command) },
                shape = M3Shapes.FilterChip,
                label = { Text(label) },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = colors.surfaceContainerHigh,
                    labelColor = colors.onSurface,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = false,
                    borderColor = colors.outlineVariant,
                ),
            )
        }
    }
}

@Composable
private fun MicBar(brand: TvBrand, onMic: () -> Unit, onKeyboard: () -> Unit, onYouTube: () -> Unit) {
    val example = if (brand == TvBrand.Lg) "Chiếu màn hình" else "Âm lượng 10"
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, contentColor = colors.onSurface, shadowElevation = 0.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onMic,
                    modifier = Modifier.weight(1f).height(56.dp),
                    shape = M3Shapes.PrimaryButton,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                ) {
                    Icon(painterResource(R.drawable.ic_mic), null)
                    Spacer(Modifier.width(10.dp))
                    Text("Nói với tivi", style = MaterialTheme.typography.titleMedium)
                }
                FloatingActionButton(
                    onClick = onKeyboard,
                    shape = M3Shapes.Fab,
                    containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) { Icon(painterResource(R.drawable.ic_keyboard), "Bàn phím tivi") }
                FloatingActionButton(
                    onClick = onYouTube,
                    shape = M3Shapes.Fab,
                    containerColor = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                ) { Icon(painterResource(R.drawable.ic_search), "Tìm YouTube") }
            }
            Text(
                "“Tìm nhạc bolero trên YouTube” · “$example” · “Tắt tivi sau 30 phút”",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}
