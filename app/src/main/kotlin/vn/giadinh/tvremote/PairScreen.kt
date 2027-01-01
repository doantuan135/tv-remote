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
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun PairScreen(state: RemoteState, model: RemoteViewModel) = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
    var manual by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Ghép đôi\nvới tivi", style = MaterialTheme.typography.displaySmall)
        Text("Bật tivi LG, để điện thoại cùng Wi-Fi. Chỉ cần làm một lần.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Button(model::findTv, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) { Text("Tìm tivi") }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.message?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        state.foundHosts.forEach { host ->
            FilledTonalButton({ model.pair(host) }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !state.busy) { Text("Ghép với tivi $host") }
        }
        Spacer(Modifier.height(24.dp))
        Text("Không tìm thấy? Nhập địa chỉ IP xem trong Cài đặt mạng của tivi.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            manual, { manual = it }, Modifier.fillMaxWidth(), label = { Text("Địa chỉ IP") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        OutlinedButton({ model.pair(manual) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy && manual.isNotBlank()) { Text("Ghép theo IP") }
    }
}
