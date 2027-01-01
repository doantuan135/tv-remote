package vn.giadinh.tvremote

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: RemoteViewModel by viewModels()

    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.let(model::onSpeech)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            RemoteTheme { if (state.paired) RemoteScreen(state, model, ::listen) else PairScreen(state, model) }
        }
        handleVoiceIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceIntent(intent)
    }

    override fun onStart() { super.onStart(); model.onStart() }
    override fun onStop() { super.onStop(); model.onStop() }

    private fun handleVoiceIntent(intent: Intent?) {
        if (intent?.action != ACTION_VOICE) return
        intent.action = null
        if (model.state.value.paired) {
            window.decorView.post(::listen)
        } else {
            model.say("Hãy ghép đôi với tivi trước")
        }
    }

    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ví dụ: tìm nhạc bolero trên YouTube, âm lượng 15")
        try { speech.launch(intent) } catch (_: ActivityNotFoundException) { model.say("Điện thoại chưa có ứng dụng Google để nghe giọng nói") }
    }

    companion object {
        const val ACTION_VOICE = "vn.giadinh.tvremote.ACTION_VOICE"
    }
}
