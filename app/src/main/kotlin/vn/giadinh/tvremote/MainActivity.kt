package vn.giadinh.tvremote

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: RemoteViewModel by viewModels()

    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.let(model::onSpeech)
    }

    private val castRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            ScreenCastService.start(this, result.resultCode, data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val castState by ScreenCastService.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.pendingCastAction) {
                when (state.pendingCastAction) {
                    CastAction.Start -> { model.consumeCastAction(); startCast() }
                    CastAction.Stop -> { model.consumeCastAction(); ScreenCastService.stop(this@MainActivity) }
                    null -> Unit
                }
            }
            LaunchedEffect(castState) {
                val err = castState as? CastState.Error ?: return@LaunchedEffect
                model.say(err.message)
                ScreenCastService.clearError()
            }
            RemoteTheme(palette = state.palette) {
                if (state.paired) {
                    RemoteScreen(
                        state = state,
                        castState = castState,
                        model = model,
                        onMic = ::listen,
                        onToggleCast = {
                            if (castState is CastState.Casting || castState is CastState.Starting) {
                                ScreenCastService.stop(this)
                            } else {
                                startCast()
                            }
                        },
                        onReopenCast = { ScreenCastService.reopenOnTv(this) },
                    )
                } else {
                    PairScreen(state, model)
                }
            }
        }
        handleVoiceIntent(intent)
    }

    private fun startCast() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        castRequest.launch(manager.createScreenCaptureIntent())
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
