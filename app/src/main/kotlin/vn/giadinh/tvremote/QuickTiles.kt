package vn.giadinh.tvremote

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TILE_TIMEOUT_MS = 12_000L

/** Nut Quick Settings mo ngay mic ra lenh cho tivi. */
class VoiceTileService : TileService() {
    override fun onStartListening() {
        val paired = (application as RemoteApp).store.saved != null
        qsTile?.apply {
            state = if (paired) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = if (paired) "Chạm để nói" else "Chưa ghép đôi"
            }
            updateTile()
        }
    }

    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        unlockAndRun { openActivity(intent) }
    }

    private fun openActivity(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(this, 10, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Nut Quick Settings tat tivi ngay khong can mo app. */
class PowerOffTileService : TileService() {
    override fun onStartListening() {
        val paired = (application as RemoteApp).store.saved != null
        updateSubtitle(if (paired) "Tivi nhà" else "Chưa ghép đôi")
    }

    override fun onClick() {
        val app = application as RemoteApp
        if (app.store.saved == null) {
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(this, 11, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }
        updateSubtitle("Đang tắt…")
        val appContext = applicationContext
        // Khong huy theo vong doi TileService: nguoi dung vuot dong bang Quick Settings ngay sau khi bam.
        CoroutineScope(Dispatchers.IO).launch {
            val feedback = try {
                withTimeout(TILE_TIMEOUT_MS) { app.session.use { it.powerOff() } }
                "Đã tắt tivi"
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                e.message ?: "Không tắt được tivi"
            }
            withContext(Dispatchers.Main) {
                try { updateSubtitle("Tivi nhà") } catch (_: Exception) {}
                Toast.makeText(appContext, feedback, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun updateSubtitle(text: String) {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) subtitle = text
            updateTile()
        }
    }
}
