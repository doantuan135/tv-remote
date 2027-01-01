package vn.giadinh.tvremote

import android.content.Context
import android.os.SystemClock
import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.giadinh.tvremote.core.ANDROID_REMOTE_PORT
import vn.giadinh.tvremote.core.AndroidTv
import vn.giadinh.tvremote.core.AndroidTvConnection
import vn.giadinh.tvremote.core.AndroidTvPairing
import vn.giadinh.tvremote.core.LgTv
import vn.giadinh.tvremote.core.Network
import vn.giadinh.tvremote.core.TV_PORT
import vn.giadinh.tvremote.core.Tv
import vn.giadinh.tvremote.core.TvBrand
import vn.giadinh.tvremote.core.TvConnection
import vn.giadinh.tvremote.core.WrongCodeException
import vn.giadinh.tvremote.core.WrongTvException
import vn.giadinh.tvremote.core.openOrFind

private const val WAKE_ATTEMPTS = 5
private const val MANUAL_TIMEOUT_MS = 4_000
private const val FRESH_MS = 10_000L
private const val WAKE_INTERVAL_MS = 2_500L

data class FoundTv(val host: String, val brand: TvBrand)

private val TvBrand.port get() = when (this) {
    TvBrand.Lg -> TV_PORT
    TvBrand.Android -> ANDROID_REMOTE_PORT
}

class TvSession(private val context: Context, private val store: TvStore) {
    private val lock = Mutex()
    private var tv: Tv? = null
    private var lastUsed = 0L
    private var pairing: Pair<String, AndroidTvPairing>? = null

    private fun network() = HomeNetwork.current(context) ?: throw IOException("Điện thoại chưa vào Wi-Fi nhà")

    suspend fun scan(): List<FoundTv> = coroutineScope {
        val network = network()
        val hosts = Network.neighbours(network.ip)
        TvBrand.entries
            .map { brand -> async { Network.findOpen(hosts, brand.port, network.sockets).map { FoundTv(it, brand) } } }
            .flatMap { it.await() }
    }

    /** Nhap IP bang tay thi xem cong nao mo de biet loai tivi. */
    suspend fun brandOf(host: String): TvBrand = coroutineScope {
        val sockets = network().sockets
        // Nhap tay thuong la luc quet khong thay, nen cho lau hon han luc quet.
        TvBrand.entries
            .map { brand -> async { brand.takeIf { Network.findOpen(listOf(host), it.port, sockets, MANUAL_TIMEOUT_MS).isNotEmpty() } } }
            .awaitAll().filterNotNull().firstOrNull()
            ?: throw IOException("Không thấy tivi ở $host. Hãy bật tivi và kiểm tra cùng Wi-Fi.")
    }

    /** Ghep doi LG: nguoi dung bam Dong y tren tivi. */
    suspend fun pair(host: String, onPrompt: () -> Unit) = lock.withLock {
        val (connection, credentials) = TvConnection.open(host, null, network().sockets, onPrompt = onPrompt)
        tv?.close()
        val fresh = LgTv(connection)
        tv = fresh
        store.saved = SavedTv(host, credentials, runCatching { fresh.macs() }.getOrDefault(emptyList()))
    }

    /** Ghep doi Android TV, buoc 1: tivi hien ma. */
    suspend fun startCodePairing(host: String) = lock.withLock {
        pairing?.second?.close()
        pairing = null
        pairing = host to AndroidTvPairing.start(host, network().sockets)
    }

    /** Buoc 2: go sai thi nem [WrongCodeException] va van cho go lai. */
    suspend fun finishCodePairing(code: String) = lock.withLock {
        val (host, pending) = pairing ?: throw IOException("Phiên ghép đôi đã hết. Hãy ghép lại.")
        val macs = pending.tvMacs
        val credentials = try {
            pending.finish(code)
        } catch (e: WrongCodeException) {
            throw e
        } catch (e: IOException) {
            pairing = null
            throw e
        }
        pairing = null
        tv?.close()
        tv = null
        store.saved = SavedTv(host, credentials, macs, TvBrand.Android)
    }

    suspend fun cancelPairing() = lock.withLock {
        pairing?.second?.close()
        pairing = null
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
        val fresh = openOrFind(
            searchWhenRefused = saved.brand == TvBrand.Android,
            open = { open(saved.host, saved, network) },
            find = { rediscover(saved, network) },
            notFound = { IOException(notFoundReason(it), it) },
        )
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
        val hosts = Network.findOpen(Network.neighbours(network.ip) - saved.host, saved.brand.port, network.sockets)
        return hosts.firstNotNullOfOrNull { host ->
            try { open(host, saved, network) } catch (_: IOException) { null }
        }
    }

    private suspend fun open(host: String, saved: SavedTv, network: HomeNetwork): Tv = when (saved.brand) {
        TvBrand.Lg -> {
            val (connection, credentials) = TvConnection.open(host, saved.credentials, network.sockets)
            if (host != saved.host || credentials != saved.credentials) store.saved = saved.copy(host = host, credentials = credentials)
            LgTv(connection)
        }
        TvBrand.Android -> {
            val connection = AndroidTvConnection.open(host, saved.credentials, network.sockets)
            if (host != saved.host) store.saved = saved.copy(host = host)
            AndroidTv(connection)
        }
    }

    /** Tivi con nghe mang thi danh thuc qua ket noi; tat han thi gui them goi WoL. */
    suspend fun wake() {
        val saved = store.saved ?: throw IOException("Chưa ghép đôi tivi")
        val network = network()
        if (saved.brand == TvBrand.Lg && saved.macs.isEmpty()) throw IOException("Chưa biết địa chỉ MAC của tivi")
        var isKeySent = false
        repeat(WAKE_ATTEMPTS) {
            if (saved.macs.isNotEmpty()) Network.wake(saved.macs, network.broadcast, network::bind)
            if (saved.brand == TvBrand.Lg) delay(WAKE_INTERVAL_MS)
            val isOn = try {
                use {
                    // Phim nguon cua Android TV la nut dao trang thai: chi bam mot lan, sau do chi cho tivi bao da bat.
                    if (!isKeySent) {
                        isKeySent = true
                        it.powerOn()
                    }
                    it.isOn()
                }
            } catch (_: IOException) {
                false
            }
            if (isOn) return
            if (saved.brand == TvBrand.Android) delay(WAKE_INTERVAL_MS)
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
