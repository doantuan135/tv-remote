package vn.giadinh.tvremote.core

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/** Thiet bi tra loi khong phai tivi da ghep doi. */
class WrongTvException : CertificateException("Không phải tivi đã ghép đôi")

/**
 * Tivi LG dung chung chi tu ky, rieng tung may. Lan ghep doi dau ghi lai dau van tay;
 * tu do ve sau chi noi chuyen voi dung chung chi ay. Chi dung cho ket noi toi tivi.
 */
internal class PinnedTls(private val expectedPin: String?) : X509TrustManager {
    @Volatile var seenPin: String? = null
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val cert = chain?.firstOrNull() ?: throw CertificateException("Khong co chung chi")
        val pin = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
        // Ngay trong lan ghep dau, cac ket noi sau (cong remote) cung phai dung chung chi da thay.
        val required = expectedPin ?: seenPin
        if (required != null && pin != required) throw WrongTvException()
        seenPin = pin
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Khong dung")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    /** [keys] la chung chi cua dien thoai, chi Android TV moi doi. */
    fun context(keys: Array<KeyManager>? = null): SSLContext =
        SSLContext.getInstance("TLS").apply { init(keys, arrayOf(this@PinnedTls), null) }

    fun client(sockets: SocketFactory?): OkHttpClient {
        val tls = context()
        return OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, this)
            // Chung chi ghi ten LG_TV_xxx chu khong ghi IP; danh tinh da do dau van tay dam bao.
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .apply { if (sockets != null) socketFactory(sockets) }
            .build()
    }
}
