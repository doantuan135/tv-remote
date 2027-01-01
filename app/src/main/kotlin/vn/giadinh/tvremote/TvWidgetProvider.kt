package vn.giadinh.tvremote

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val WIDGET_TIMEOUT_MS = 12_000L
private const val WIDGET_VOL_STEP = 3

class TvWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_remote).apply {
            setOnClickPendingIntent(R.id.widget_mic, voiceIntent(context))
            setOnClickPendingIntent(R.id.widget_vol_down, actionIntent(context, WidgetActionReceiver.ACTION_VOL_DOWN, 1))
            setOnClickPendingIntent(R.id.widget_vol_up, actionIntent(context, WidgetActionReceiver.ACTION_VOL_UP, 2))
            setOnClickPendingIntent(R.id.widget_power, actionIntent(context, WidgetActionReceiver.ACTION_POWER_OFF, 3))
        }
        appWidgetIds.forEach { appWidgetManager.updateAppWidget(it, views) }
    }

    private fun voiceIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_VOICE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, WidgetActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/** Receiver noi bo (exported=false) de chi widget cua app moi gui duoc lenh dieu khien. */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as RemoteApp
        if (app.store.saved == null) {
            Toast.makeText(context, "Chưa ghép đôi với tivi", Toast.LENGTH_SHORT).show()
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val feedback = try {
                    withTimeout(WIDGET_TIMEOUT_MS) {
                        when (action) {
                            ACTION_VOL_UP -> adjustVolume(app, WIDGET_VOL_STEP)
                            ACTION_VOL_DOWN -> adjustVolume(app, -WIDGET_VOL_STEP)
                            ACTION_POWER_OFF -> app.session.use { it.powerOff() }.let { "Đã tắt tivi" }
                            else -> null
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException && e !is TimeoutCancellationException) throw e
                    e.message ?: "Không điều khiển được tivi"
                }
                if (feedback != null) withContext(Dispatchers.Main) {
                    Toast.makeText(context, feedback, Toast.LENGTH_SHORT).show()
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun adjustVolume(app: RemoteApp, delta: Int): String = app.session.use { tv ->
        val next = (tv.volume().level + delta).coerceIn(0, 100)
        tv.setVolume(next)
        "Âm lượng: $next"
    }

    companion object {
        const val ACTION_VOL_UP = "vn.giadinh.tvremote.WIDGET_VOL_UP"
        const val ACTION_VOL_DOWN = "vn.giadinh.tvremote.WIDGET_VOL_DOWN"
        const val ACTION_POWER_OFF = "vn.giadinh.tvremote.WIDGET_POWER_OFF"
    }
}
