package vn.giadinh.tvremote

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.giadinh.tvremote.core.AppRelease
import vn.giadinh.tvremote.core.Command
import vn.giadinh.tvremote.core.YouTubeVideo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardSheet(onDismiss: () -> Unit, model: RemoteViewModel) {
    val colors = MaterialTheme.colorScheme
    var text by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = M3Shapes.Card,
        containerColor = colors.surfaceContainer,
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Bàn phím cho tivi", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            Text(
                "Mở sẵn ô tìm kiếm trên tivi rồi gõ ở đây để gửi nhanh.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                shape = M3Shapes.Fab,
                label = { Text("Nhập chữ gửi lên tivi") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (text.isNotEmpty()) {
                        model.sendText(text, submit = true)
                        text = ""
                    }
                }),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        model.sendText(text, submit = true)
                        text = ""
                    },
                    enabled = text.isNotEmpty(),
                    shape = M3Shapes.PrimaryButton,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                    modifier = Modifier.weight(1f),
                ) { Text("Gửi & Enter") }
                FilledTonalButton(
                    onClick = {
                        model.sendText(text, submit = false)
                        text = ""
                    },
                    enabled = text.isNotEmpty(),
                    shape = M3Shapes.PrimaryButton,
                    elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(colors.primaryContainer, colors.onPrimaryContainer),
                ) { Text("Gửi chữ") }
                FilledTonalIconButton(
                    onClick = { model.deleteTvChars(1) },
                    modifier = Modifier.size(48.dp),
                    shape = M3Shapes.Fab,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainerHigh, colors.onSurface),
                ) { Icon(painterResource(R.drawable.ic_backspace), "Xóa ký tự trên tivi") }
                FilledTonalIconButton(
                    onClick = { model.sendTvEnter() },
                    modifier = Modifier.size(48.dp),
                    shape = M3Shapes.Fab,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainerHigh, colors.onSurface),
                ) { Icon(painterResource(R.drawable.ic_return), "Nhấn Enter trên tivi") }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YouTubeSheet(state: RemoteState, onDismiss: () -> Unit, model: RemoteViewModel) {
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf(state.youtubeQuery) }
    LaunchedEffect(state.youtubeQuery) { if (state.youtubeQuery.isNotBlank()) query = state.youtubeQuery }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = M3Shapes.Card,
        containerColor = colors.surfaceContainer,
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Tìm video YouTube", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    shape = M3Shapes.Fab,
                    label = { Text("Tên bài hát, phim, kênh…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { model.searchYouTube(query, autoPlay = false) }),
                )
                FilledTonalIconButton(
                    onClick = { model.searchYouTube(query, autoPlay = false) },
                    enabled = query.isNotBlank() && !state.youtubeLoading,
                    modifier = Modifier.size(56.dp),
                    shape = M3Shapes.Fab,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(colors.primaryContainer, colors.onPrimaryContainer),
                ) { Icon(painterResource(R.drawable.ic_search), "Tìm kiếm") }
            }
            if (state.youtubeLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.playingVideoId != null) {
                Surface(
                    shape = M3Shapes.Card,
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                    shadowElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            "Chọn tài khoản trên tivi:",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalIconButton(
                            onClick = { model.run(Command.Press("LEFT")) },
                            modifier = Modifier.size(40.dp),
                            shape = M3Shapes.Fab,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainerHigh, colors.onSurface),
                        ) { Icon(painterResource(R.drawable.ic_left), "Sang trái") }
                        Button(
                            onClick = { model.run(Command.Press("ENTER")) },
                            shape = M3Shapes.PrimaryButton,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp),
                        ) { Text("OK") }
                        FilledTonalIconButton(
                            onClick = { model.run(Command.Press("RIGHT")) },
                            modifier = Modifier.size(40.dp),
                            shape = M3Shapes.Fab,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(colors.surfaceContainerHigh, colors.onSurface),
                        ) { Icon(painterResource(R.drawable.ic_right), "Sang phải") }
                    }
                }
            }
            if (state.youtubeResults.isEmpty() && !state.youtubeLoading) {
                Text(
                    "Gõ từ khóa rồi bấm tìm, hoặc nói “tìm nhạc bolero trên YouTube”.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.youtubeResults, key = YouTubeVideo::id) { video ->
                        VideoRow(video, isPlaying = state.playingVideoId == video.id) { model.playYouTube(video) }
                    }
                }
            }
            Spacer(Modifier.size(8.dp))
        }
    }
}

@Composable
private fun VideoRow(video: YouTubeVideo, isPlaying: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = M3Shapes.Card,
        color = if (isPlaying) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (isPlaying) colors.onPrimaryContainer else colors.onSurface,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_play),
                contentDescription = null,
                tint = if (isPlaying) colors.onPrimaryContainer else colors.primary,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    video.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isPlaying) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    video.channel.takeIf { it.isNotBlank() },
                    video.duration ?: "Trực tiếp",
                    if (isPlaying) "Đang mở" else null,
                ).joinToString(" · ")
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isPlaying) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun UpdateDialog(
    currentVersion: String,
    release: AppRelease,
    progress: Float?,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sizeText = if (release.apkSize > 0) String.format(java.util.Locale.US, "%.1f MB", release.apkSize / 1_048_576.0) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = M3Shapes.Card,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("Cập nhật v${release.version}", color = colors.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val sub = listOfNotNull("Đang dùng v$currentVersion", sizeText).joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (release.notes.isNotBlank()) Text(release.notes, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Đang tải… ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onInstall,
                enabled = progress == null,
                shape = M3Shapes.PrimaryButton,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
            ) {
                Text(if (progress == null) "Tải & Cài đặt" else "Đang tải…")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = M3Shapes.PrimaryButton) {
                Text(if (progress == null) "Để sau" else "Hủy")
            }
        },
    )
}
