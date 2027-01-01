package vn.giadinh.tvremote.core

import java.io.IOException
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.tls.HeldCertificate

// Giao thuc Android TV Remote v2, chuyen tu thu vien androidtvremote2 (Apache-2.0).

const val ANDROID_REMOTE_PORT = 6466

private const val READY_TIMEOUT_MS = 6_000L

/** Tivi ping 5 giay mot lan; im qua lau nghia la ket noi da chet. */
private const val SILENCE_TIMEOUT_MS = 16_000

// PING | KEY | IME | POWER | VOLUME | APP_LINK
private const val OUR_FEATURES = 1 or 2 or 4 or 32 or 64 or 512

private const val CONFIGURE = 1
private const val SET_ACTIVE = 2
private const val PING_REQUEST = 8
private const val PING_RESPONSE = 9
private const val KEY_INJECT = 10
private const val IME_KEY_INJECT = 20
private const val IME_BATCH_EDIT = 21
private const val IME_SHOW_REQUEST = 22
private const val START = 40
private const val VOLUME_LEVEL = 50
private const val APP_LINK = 90
private const val SHORT_PRESS = 3

data class AndroidVolume(val level: Int, val max: Int, val muted: Boolean)

/** Mot phien dieu khien toi Android TV. Cac ham gui phai goi tren luong nen. */
class AndroidTvConnection private constructor(private val socket: SSLSocket) {
    private val ready = CompletableDeferred<Unit>()
    private val volumeState = MutableStateFlow<AndroidVolume?>(null)
    private val powerState = MutableStateFlow<Boolean?>(null)
    private val appState = MutableStateFlow<String?>(null)
    val volume: StateFlow<AndroidVolume?> = volumeState.asStateFlow()

    /** Goi cua app dang o man hinh tivi, null la tivi chua bao. */
    val currentApp: StateFlow<String?> = appState.asStateFlow()

    /** null la chua biet. */
    val isPowered: StateFlow<Boolean?> = powerState.asStateFlow()

    @Volatile var isOpen = true
        private set
    /** Tivi co dua link web sang YouTube khong; null la chua biet. */
    @Volatile var webLinkWorks: Boolean? = null
    @Volatile private var heardAt = System.nanoTime()

    /** Tivi im bao lau roi. */
    val quietMs: Long get() = (System.nanoTime() - heardAt) / 1_000_000
    private var features = OUR_FEATURES

    // O nhap chu dang mo tren tivi; tivi bo qua chu gui toi neu hai so nay sai.
    @Volatile private var imeCounter = 0
    @Volatile private var fieldCounter = 0

    private fun send(build: ProtoWriter.() -> Unit) {
        if (!isOpen) throw IOException("Mất kết nối với tivi")
        val data = ProtoWriter().apply(build).toByteArray()
        try {
            synchronized(this) { socket.outputStream.writeFrame(data) }
        } catch (e: IOException) {
            close()
            throw IOException("Mất kết nối với tivi", e)
        }
    }

    fun sendKey(code: Int) = send {
        message(KEY_INJECT) {
            int(1, code)
            int(2, SHORT_PRESS)
        }
    }

    fun sendLink(link: String) = send { message(APP_LINK) { string(1, link) } }

    fun sendText(text: String) = send {
        message(IME_BATCH_EDIT) {
            int(1, imeCounter)
            int(2, fieldCounter)
            message(3) {
                int(1, 1)
                message(2) {
                    int(1, text.length)
                    int(2, text.length)
                    string(3, text)
                }
            }
        }
    }

    private fun handle(message: ProtoMessage) {
        message.message(CONFIGURE)?.let { offered ->
            features = OUR_FEATURES and offered.int(1)
            send {
                message(CONFIGURE) {
                    int(1, features)
                    message(2) {
                        int(3, 1)
                        string(4, "1")
                        string(5, "atvremote")
                        string(6, "1.0.0")
                    }
                }
            }
        }
        if (message.bytes(SET_ACTIVE) != null) send { message(SET_ACTIVE) { int(1, features) } }
        message.message(PING_REQUEST)?.let { ping -> send { message(PING_RESPONSE) { int(1, ping.int(1)) } } }
        message.message(IME_KEY_INJECT)?.let { inject ->
            inject.message(1)?.let { app ->
                imeCounter = app.int(1)
                if (app.bytes(12) != null) appState.value = app.string(12)
            }
            inject.message(2)?.let { fieldCounter = it.int(1) }
        }
        message.message(IME_SHOW_REQUEST)?.message(2)?.let { fieldCounter = it.int(1) }
        message.message(IME_BATCH_EDIT)?.let { edit ->
            if (imeCounter == 0) imeCounter = edit.int(1)
            if (fieldCounter == 0) fieldCounter = edit.int(2)
        }
        message.message(VOLUME_LEVEL)?.let { volumeState.value = AndroidVolume(it.int(7), it.int(6), it.int(8) != 0) }
        message.message(START)?.let {
            powerState.value = it.int(1) != 0
            ready.complete(Unit)
        }
    }

    private fun readLoop() {
        var failure = IOException("Tivi đã ngắt kết nối")
        try {
            val input = socket.inputStream.buffered()
            while (true) {
                val frame = input.readFrame() ?: break
                heardAt = System.nanoTime()
                handle(ProtoMessage.parse(frame))
            }
        } catch (e: IOException) {
            failure = e
        } finally {
            ready.completeExceptionally(failure)
            close()
        }
    }

    fun close() {
        isOpen = false
        closeInBackground(socket)
    }

    companion object {
        /** Xong khi tivi bao trang thai nguon. Chung chi tivi khong khop [saved] thi dut ngay. */
        suspend fun open(
            host: String,
            saved: Credentials,
            sockets: SocketFactory? = null,
            port: Int = ANDROID_REMOTE_PORT,
            deadlineMs: Long = CONNECT_DEADLINE_MS,
        ): AndroidTvConnection = withContext(Dispatchers.IO) {
            val identity = HeldCertificate.decode(saved.clientKey)
            val tls = PinnedTls(saved.pin)
            val plain = newSocket(sockets)
            val socket = try {
                closingAfter(deadlineMs, plain) { openAndroidSocket(plain, host, port, identity, tls) }
            } catch (e: IOException) {
                throw asRefusal(e, isKnownTv = tls.seenPin != null)
            }
            socket.soTimeout = SILENCE_TIMEOUT_MS
            val connection = AndroidTvConnection(socket)
            thread(isDaemon = true, name = "atv-read") { connection.readLoop() }
            var isReady = false
            try {
                withTimeout(READY_TIMEOUT_MS) { connection.ready.await() }
                isReady = true
                connection
            } catch (e: TimeoutCancellationException) {
                throw IOException("Tivi không trả lời", e)
            } catch (e: IOException) {
                throw asRefusal(e, isKnownTv = true)
            } finally {
                if (!isReady) connection.close()
            }
        }
    }
}
