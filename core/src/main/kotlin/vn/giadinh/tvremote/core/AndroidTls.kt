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
import javax.net.SocketFactory
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import kotlin.concurrent.thread
import okhttp3.tls.HeldCertificate

private const val CONNECT_TIMEOUT_MS = 4_000
private const val HANDSHAKE_TIMEOUT_MS = 6_000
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

/** Mo ket noi TLS toi tivi, co trinh chung chi cua dien thoai. Goi tren luong nen. */
internal fun openAndroidSocket(host: String, port: Int, identity: HeldCertificate, tls: PinnedTls, sockets: SocketFactory?): SSLSocket {
    val plain = (sockets ?: SocketFactory.getDefault()).createSocket()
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
