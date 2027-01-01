package vn.giadinh.tvremote.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.tls.HeldCertificate

// Giao thuc ghep doi "Polo" cua Android TV, chuyen tu thu vien androidtvremote2 (Apache-2.0).

const val ANDROID_PAIRING_PORT = 6467

private const val PROTOCOL_VERSION = 2
private const val STATUS_OK = 200
private const val HEXADECIMAL = 3
private const val CODE_LENGTH = 6
private const val ROLE_INPUT = 1
private const val TV_KEY_BITS = 2048

private const val PAIRING_REQUEST = 10
private const val PAIRING_REQUEST_ACK = 11
private const val OPTIONS = 20
private const val CONFIGURATION = 30
private const val CONFIGURATION_ACK = 31
private const val SECRET = 40
private const val SECRET_ACK = 41

private val CODE = Regex("^[0-9A-Fa-f]{$CODE_LENGTH}$")
private val MAC = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

/** Go sai ma: phien ghep doi van con, cho go lai. */
class WrongCodeException : IOException("Mã không đúng. Xem lại 6 ký tự trên tivi.")

private fun unsigned(value: BigInteger): ByteArray {
    val bytes = value.toByteArray()
    return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
}

/**
 * Bam khoa cong khai hai ben cung 4 ky tu cuoi cua ma. Byte dau phai trung 2 ky tu dau,
 * nho vay go sai bi phat hien ngay tren dien thoai va khong ai chen giua duoc.
 */
internal fun pairingSecret(phone: RSAPublicKey, tv: RSAPublicKey, code: String): ByteArray {
    val text = code.trim()
    if (!CODE.matches(text)) throw WrongCodeException()
    val typed = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val digest = MessageDigest.getInstance("SHA-256")
    listOf(phone.modulus, phone.publicExponent, tv.modulus, tv.publicExponent).forEach { digest.update(unsigned(it)) }
    digest.update(typed, 1, typed.size - 1)
    val secret = digest.digest()
    if (secret[0] != typed[0]) throw WrongCodeException()
    return secret
}

/** Mot phien ghep doi dang cho nguoi dung go ma hien tren tivi. */
class AndroidTvPairing private constructor(
    private val socket: SSLSocket,
    private val plain: Socket,
    private val identity: HeldCertificate,
    private val tls: PinnedTls,
    private val deadlineMs: Long,
) : Closeable {
    private val input: InputStream = socket.inputStream

    /** Nhieu tivi Android ghi MAC trong ten chung chi, dung de danh thuc khi tat han. */
    val tvMacs: List<String>
        get() = (socket.session.peerCertificates.first() as? X509Certificate)
            ?.subjectX500Principal?.name?.let { MAC.find(it) }?.let { listOf(it.value) }.orEmpty()

    /**
     * Ham bam ghep doi noi cac so lai khong co dau ngan, nen khoa dai bat thuong co the la khoa gia.
     * Dich vu Android TV Remote cua Google dung RSA 2048 bit, so mu 65537.
     */
    private fun tvKey(): RSAPublicKey {
        val key = socket.session.peerCertificates.first().publicKey as? RSAPublicKey
        if (key == null || key.modulus.bitLength() != TV_KEY_BITS || key.publicExponent != RSAKeyGenParameterSpec.F4) {
            throw IOException("Tivi dùng loại khóa không hỗ trợ")
        }
        return key
    }

    private fun send(field: Int, body: ProtoWriter.() -> Unit) {
        val message = ProtoWriter().apply {
            int(1, PROTOCOL_VERSION)
            int(2, STATUS_OK)
            message(field, body)
        }
        socket.outputStream.writeFrame(message.toByteArray())
    }

    private fun expect(field: Int) {
        val reply = ProtoMessage.parse(input.readFrame() ?: throw IOException("Tivi đã đóng phiên ghép đôi"))
        if (reply.int(2) != STATUS_OK || reply.bytes(field) == null) throw IOException("Tivi từ chối ghép đôi. Hãy thử lại.")
    }

    /** Sau ham nay tivi hien ma 6 ky tu. */
    private fun negotiate(clientName: String) {
        send(PAIRING_REQUEST) {
            string(1, "atvremote")
            string(2, clientName)
        }
        expect(PAIRING_REQUEST_ACK)
        send(OPTIONS) {
            message(1) {
                int(1, HEXADECIMAL)
                int(2, CODE_LENGTH)
            }
            int(3, ROLE_INPUT)
        }
        expect(OPTIONS)
        send(CONFIGURATION) {
            message(1) {
                int(1, HEXADECIMAL)
                int(2, CODE_LENGTH)
            }
            int(2, ROLE_INPUT)
        }
        expect(CONFIGURATION_ACK)
    }

    /** Go sai thi nem [WrongCodeException] va giu phien; loi khac thi phien bi dong. */
    suspend fun finish(code: String): Credentials = withContext(Dispatchers.IO) {
        val secret = pairingSecret(identity.certificate.publicKey as RSAPublicKey, tvKey(), code)
        try {
            closingAfter(deadlineMs, plain) {
                send(SECRET) { bytes(1, secret) }
                expect(SECRET_ACK)
            }
            Credentials(identity.encode(), tls.seenPin ?: throw IOException("Không đọc được chứng chỉ"))
        } catch (e: IOException) {
            throw IOException("Ghép đôi không thành. Hãy bấm ghép lại để lấy mã mới.", e)
        } finally {
            close()
        }
    }

    override fun close() = closeInBackground(socket)

    companion object {
        suspend fun start(
            host: String,
            sockets: SocketFactory? = null,
            port: Int = ANDROID_PAIRING_PORT,
            clientName: String = "Remote Tivi",
            deadlineMs: Long = EXCHANGE_DEADLINE_MS,
        ): AndroidTvPairing = withContext(Dispatchers.IO) {
            val identity = newIdentity()
            val tls = PinnedTls(null)
            val plain = newSocket(sockets)
            closingAfter(deadlineMs, plain) {
                val socket = openAndroidSocket(plain, host, port, identity, tls)
                val pairing = AndroidTvPairing(socket, plain, identity, tls, deadlineMs)
                try {
                    pairing.tvKey()
                    pairing.negotiate(clientName)
                } catch (e: IOException) {
                    pairing.close()
                    throw e
                }
                pairing
            }
        }
    }
}
