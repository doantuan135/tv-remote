package vn.giadinh.tvremote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import vn.giadinh.tvremote.core.TvBrand

@Composable
fun PairScreen(state: RemoteState, model: RemoteViewModel) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.surface, contentColor = colors.onSurface) {
        var manual by rememberSaveable { mutableStateOf("") }
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PaletteChips(selected = state.palette, onSelect = model::selectPalette)
            Text("Ghép đôi\nvới tivi", style = MaterialTheme.typography.displaySmall, color = colors.onSurface)
            Text(
                "Bật tivi (LG, Google TV hoặc Android TV), để điện thoại cùng Wi-Fi. Chỉ cần làm một lần.",
                color = colors.onSurfaceVariant,
            )
            Card(
                Modifier.fillMaxWidth(),
                shape = M3Shapes.Card,
                elevation = CardDefaults.cardElevation(0.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = model::findTv,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        enabled = !state.busy,
                        shape = M3Shapes.PrimaryButton,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        colors = ButtonDefaults.buttonColors(colors.primary, colors.onPrimary),
                    ) { Text("Tìm tivi") }
                    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.message?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = colors.onSurface) }
                    state.foundTvs.forEach { found ->
                        val kind = if (found.brand == TvBrand.Lg) "tivi LG" else "Google/Android TV"
                        FilledTonalButton(
                            onClick = { model.pair(found.host, found.brand) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            enabled = !state.busy,
                            shape = M3Shapes.PrimaryButton,
                            elevation = ButtonDefaults.filledTonalButtonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(colors.primaryContainer, colors.onPrimaryContainer),
                        ) { Text("Ghép với $kind ${found.host}") }
                    }
                }
            }
            Card(
                Modifier.fillMaxWidth(),
                shape = M3Shapes.Card,
                elevation = CardDefaults.cardElevation(0.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer, contentColor = colors.onSurface),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Không tìm thấy? Nhập địa chỉ IP xem trong Cài đặt mạng của tivi.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        manual, { manual = it }, Modifier.fillMaxWidth(),
                        label = { Text("Địa chỉ IP") }, singleLine = true,
                        shape = M3Shapes.Fab,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedButton(
                        onClick = { model.pair(manual) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        enabled = !state.busy && manual.isNotBlank(),
                        shape = M3Shapes.PrimaryButton,
                    ) { Text("Ghép theo IP") }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (state.isAwaitingCode) CodeDialog(state, model)
}

private const val CODE_LENGTH = 6

/** Ma cua Android TV gom so va chu A-F. */
@Composable
private fun CodeDialog(state: RemoteState, model: RemoteViewModel) {
    val colors = MaterialTheme.colorScheme
    var code by rememberSaveable { mutableStateOf("") }
    val isReady = code.length == CODE_LENGTH && !state.busy
    AlertDialog(
        onDismissRequest = {},
        shape = M3Shapes.Card,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("Nhập mã trên tivi", color = colors.onSurface) },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { typed ->
                    code = typed.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(CODE_LENGTH)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = M3Shapes.Fab,
                label = { Text("Mã 6 ký tự") },
                isError = state.codeError != null,
                supportingText = state.codeError?.let { error -> { Text(error) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    keyboardType = KeyboardType.Ascii,
                    autoCorrectEnabled = false,
                ),
            )
        },
        confirmButton = {
            Button(
                onClick = { model.submitCode(code) },
                enabled = isReady,
                shape = M3Shapes.PrimaryButton,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            ) { Text("Ghép đôi") }
        },
        dismissButton = { TextButton(onClick = model::cancelPairing, enabled = !state.busy, shape = M3Shapes.PrimaryButton) { Text("Hủy") } },
    )
}
