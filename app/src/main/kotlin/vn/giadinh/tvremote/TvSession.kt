package vn.giadinh.tvremote

import android.content.Context
import android.os.SystemClock
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.giadinh.tvremote.core.Network
import vn.giadinh.tvremote.core.Tv
import vn.giadinh.tvremote.core.TvConnection
import vn.giadinh.tvremote.core.TvRefusedException
import vn.giadinh.tvremote.core.WrongTvException

private const val WAKE_ATTEMPTS = 5
private const val FRESH_MS = 10_000L
private const val WAKE_INTERVAL_MS = 2_500L

class TvSession(private val context: Context, private val store: TvStore) {
    private val lock = Mutex()
    private var tv: Tv? = null
    private var lastUsed = 0L

    private fun network() = HomeNetwork.current(context) ?: throw IOException("Điện thoại chưa vào Wi-Fi nhà")

    suspend fun scan(): List<String> = network().let { Network.findOpen(Network.neighbours(it.ip), sockets = it.sockets) }

    suspend fun pair(host: String, onPrompt: () -> Unit) = lock.withLock {
        val (connection, credentials) = TvConnection.open(host, null, network().sockets, onPrompt = onPrompt)
        tv?.close()
        val fresh = Tv(connection)
        tv = fresh
        store.saved = SavedTv(host, credentials, runCatching { fresh.macs() }.getOrDefault(emptyList()))
    }

    /** Chay lenh dung mot lan, khong lap lai: lap lenh tat may hay tang tieng deu gay hai. */
    suspend fun <T> use(block: suspend (Tv) -> T): T = lock.withLock {
        block(connect()).also { lastUsed = SystemClock.elapsedRealtime() }
    }

    private suspend fun connect(): Tv {
        tv?.takeIf { it.isOpen && isResponsive(it) }?.let { return it }
        tv?.close()
        tv = null
        val saved = store.saved ?: throw IOException("Chưa ghép đôi tivi")
        val network = network()
        val fresh = try {
            open(saved.host, saved, network)
        } catch (e: TvRefusedException) {
            throw e
        } catch (e: IOException) {
            rediscover(saved, network) ?: throw IOException(notFoundReason(e), e)
        }
        tv = fresh
        return fresh
    }

    /** Ket noi de lau co the da chet ma chua biet, nen hoi thu truoc khi gui lenh that. */
    private suspend fun isResponsive(current: Tv): Boolean {
        if (SystemClock.elapsedRealtime() - lastUsed < FRESH_MS) return true
        return try { current.isOn(); true } catch (_: IOException) { false }
    }

    private fun notFoundReason(e: IOException) =
        if (generateSequence<Throwable>(e) { it.cause }.any { it is WrongTvException }) {
            "Ở địa chỉ cũ là thiết bị khác, không phải tivi đã ghép. Chỉ ghép lại nếu bạn vừa đổi tivi."
        } else {
            "Không thấy tivi. Tivi đang tắt hoặc khác mạng Wi-Fi."
        }

    /** IP tivi hay doi; chung chi da ghim giup nhan ra dung tivi o dia chi moi. */
    private suspend fun rediscover(saved: SavedTv, network: HomeNetwork): Tv? {
        val hosts = Network.findOpen(Network.neighbours(network.ip) - saved.host, sockets = network.sockets)
        return hosts.firstNotNullOfOrNull { host ->
            try { open(host, saved, network) } catch (_: IOException) { null }
        }
    }

    private suspend fun open(host: String, saved: SavedTv, network: HomeNetwork): Tv {
        val (connection, credentials) = TvConnection.open(host, saved.credentials, network.sockets)
        if (host != saved.host || credentials != saved.credentials) store.saved = saved.copy(host = host, credentials = credentials)
        return Tv(connection)
    }

    suspend fun wake() {
        val saved = store.saved ?: throw IOException("Chưa ghép đôi tivi")
        val network = network()
        if (saved.macs.isEmpty()) throw IOException("Chưa biết địa chỉ MAC của tivi")
        repeat(WAKE_ATTEMPTS) {
            Network.wake(saved.macs, network.broadcast, network::bind)
            delay(WAKE_INTERVAL_MS)
            val isOn = try { use { it.isOn() } } catch (_: IOException) { false }
            if (isOn) return
        }
        throw IOException("Tivi không bật lên. Hãy mở mục bật tivi bằng điện thoại trong Cài đặt của tivi.")
    }

    suspend fun disconnect() = lock.withLock { tv?.close(); tv = null }

    suspend fun forget() = lock.withLock {
        tv?.close()
        tv = null
        store.saved = null
    }

    suspend fun isOnline() = lock.withLock { tv?.isOpen == true }
}
