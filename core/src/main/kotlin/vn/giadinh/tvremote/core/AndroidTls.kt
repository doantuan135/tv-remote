package vn.giadinh.tvremote.core

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.tls.HeldCertificate

private const val CONNECT_TIMEOUT_MS = 4_000
private const val HANDSHAKE_TIMEOUT_MS = 6_000
internal const val EXCHANGE_DEADLINE_MS = 15_000L
// Ngan hon 12 giay cua nut nhanh va widget, de con kip tim lai tivi o dia chi khac.
internal const val CONNECT_DEADLINE_MS = 7_000L
private const val ALIAS = "phone"
private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Chung chi tu ky cua dien thoai; Android TV nho no thay cho mat khau. */
internal fun newIdentity(): HeldCertificate {
    val now = System.currentTimeMillis()
    return HeldCertificate.Builder()
        // Tivi xoa chung chi cu trung ten khi ghep may moi, nen moi lan ghep phai co ten rieng.
        .commonName("Remote Tivi ${UUID.randomUUID()}")
        // Lui mot ngay phong khi dong ho tivi chay cham.
        .validityInterval(now - DAY_MS, now + TimeUnit.DAYS.toMillis(20 * 365))
        .rsa2048()
        .build()
}

internal fun HeldCertificate.encode(): String = certificatePem() + privateKeyPkcs8Pem()

/** Luon dua ra chung chi cua dien thoai, khong phu thuoc danh sach noi cap ma tivi gui. */
private class IdentityKeys(private val identity: HeldCertificate) : X509ExtendedKeyManager() {
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
    override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.certificate)
    override fun getPrivateKey(alias: String?): PrivateKey = identity.keyPair.private
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
}

internal fun newSocket(sockets: SocketFactory?): Socket = (sockets ?: SocketFactory.getDefault()).createSocket()

/**
 * soTimeout chi tinh tung lan doc, nen may la nho giot tung byte co the giu ket noi mai.
 * Het han hoac ben goi bo cuoc thi dong socket goc, lenh doc dang chan moi chiu bung ra.
 * (Dong socket TLS giua luc bat tay co the tu treo.)
 */
internal suspend fun <T> closingAfter(deadlineMs: Long, plain: Socket, exchange: () -> T): T {
    val isExpired = AtomicBoolean()
    val isDone = AtomicBoolean()
    var isKept = false
    try {
        return coroutineScope {
            // Chay ngay toi delay, nen lenh huy den luc nao cung di qua finally.
            val watchdog = launch(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
                try {
                    delay(deadlineMs)
                    isExpired.set(true)
                } finally {
                    if (!isDone.get()) runCatching { plain.close() }
                }
            }
            try {
                exchange()
            } catch (e: IOException) {
                ensureActive() // loi do ta dong socket khi bi huy thi bao la huy, khong phai loi tivi
                if (!isExpired.get()) throw e
                throw SocketTimeoutException("Tivi trả lời quá chậm. Hãy thử lại.").apply { initCause(e) }
            } finally {
                isDone.set(true)
                watchdog.cancel()
            }
        }.also { isKept = true }
    } finally {
        // Bi huy hay loi thi ket qua bi bo di, khong ai dong ho nua.
        if (!isKept) runCatching { plain.close() }
    }
}

/** Mo ket noi TLS toi tivi tren [plain], co trinh chung chi cua dien thoai. Goi tren luong nen. */
internal fun openAndroidSocket(plain: Socket, host: String, port: Int, identity: HeldCertificate, tls: PinnedTls): SSLSocket {
    try {
        plain.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        plain.soTimeout = HANDSHAKE_TIMEOUT_MS
        val socket = tls.context(arrayOf(IdentityKeys(identity))).socketFactory.createSocket(plain, host, port, true) as SSLSocket
        socket.startHandshake()
        return socket
    } catch (e: IOException) {
        runCatching { plain.close() }
        throw e
    }
}

/** Dong TLS co gui goi tin, ma Android cam goi mang tren luong giao dien. */
internal fun closeInBackground(socket: Socket) {
    thread(isDaemon = true, name = "atv-close") { runCatching { socket.close() } }
}

/**
 * [isKnownTv]: tivi da trinh dung chung chi da ghim. Neu no cup may truoc khi noi gi
 * thi la no khong nhan chung chi cua dien thoai (tuy may bao loi TLS hoac dut thang).
 */
internal fun asRefusal(error: IOException, isKnownTv: Boolean): IOException =
    if (!isKnownTv || error is SocketTimeoutException) error
    else TvRefusedException("Tivi không nhận điện thoại này. Hãy thử lại, nếu vẫn vậy thì ghép đôi lại.")
