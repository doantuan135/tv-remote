package vn.giadinh.tvremote

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private const val FIRE_TIMEOUT_MS = 45_000L

class RemoteApp : Application() {
    val store by lazy { TvStore(this) }
    val session by lazy { TvSession(this, store) }
    val sleepTimer by lazy { SleepTimer(this, store) }
    val updater by lazy { AppUpdater(this) }
}

/** Hen gio bang bao thuc he thong nen van chay khi app da dong va man hinh da khoa. */
class SleepTimer(private val context: Context, private val store: TvStore) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    private fun fireIntent() = PendingIntent.getBroadcast(
        context, 0, Intent(context, SleepTimerReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun schedule(at: Long) {
        val showApp = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, showApp), fireIntent())
        store.sleepAt = at
        store.sleepError = null
    }

    fun cancel() {
        alarms.cancel(fireIntent())
        store.sleepAt = 0
    }
}

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RemoteApp
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) return restore(app)
        if (app.store.sleepAt == 0L) return
        app.store.sleepAt = 0
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(FIRE_TIMEOUT_MS) { app.session.use { it.powerOff() } }
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                app.store.sleepError = "Hẹn giờ tắt không thành công: ${e.message}"
            } finally {
                pending.finish()
            }
        }
    }

    /** Khoi dong lai dien thoai lam mat bao thuc; dat lai neu chua toi gio. */
    private fun restore(app: RemoteApp) {
        val at = app.store.sleepAt
        app.store.sleepAt = 0
        if (at <= System.currentTimeMillis()) return
        try {
            app.sleepTimer.schedule(at)
        } catch (_: SecurityException) {
            app.store.sleepError = "Điện thoại khởi động lại nên đã mất hẹn giờ tắt tivi"
        }
    }
}
