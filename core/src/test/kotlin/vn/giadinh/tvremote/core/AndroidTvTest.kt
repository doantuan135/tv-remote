package vn.giadinh.tvremote.core

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

private fun pinOf(cert: X509Certificate) =
    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }

/** May chu TLS gia, doi dien thoai trinh chung chi nhu Android TV that. */
private class FakeAndroidTv(
    private val trustPhone: Boolean = true,
    val certificate: HeldCertificate = HeldCertificate.Builder().commonName("atv-test").rsa2048().build(),
) : AutoCloseable {
    @Volatile var phoneCertificate: X509Certificate? = null
    private val sockets = CopyOnWriteArrayList<SSLSocket>()

    private val trust = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (!trustPhone) throw java.security.cert.CertificateException("unknown phone")
            phoneCertificate = chain?.firstOrNull()
        }
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private val server: SSLServerSocket = SSLContext.getInstance("TLS").let { context ->
        val keys = HandshakeCertificates.Builder().heldCertificate(certificate).build().keyManager
        context.init(arrayOf(keys), arrayOf(trust), null)
        (context.serverSocketFactory.createServerSocket(0) as SSLServerSocket).apply { needClientAuth = true }
    }
    val port get() = server.localPort

    fun serve(session: (SSLSocket) -> Unit) = apply {
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    val socket = server.accept() as SSLSocket
                    sockets += socket
                    thread(isDaemon = true) { runCatching { socket.startHandshake(); session(socket) } }
                }
            }
        }
    }

    override fun close() {
        sockets.forEach { runCatching { it.close() } }
        server.close()
    }
}

private fun SSLSocket.receive(): ProtoMessage? = inputStream.readFrame()?.let(ProtoMessage::parse)
private fun SSLSocket.transmit(build: ProtoWriter.() -> Unit) = outputStream.writeFrame(ProtoWriter().apply(build).toByteArray())

/** Kich ban dieu khien: cau hinh, kich hoat, trang thai nguon, roi ghi lai moi lenh nhan duoc. */
private class RemoteScript(
    @Volatile var powered: Boolean = true,
    private val volume: Int? = 5,
    private val max: Int = 15,
    private val obeysPower: Boolean = true,
    private val frontApp: String? = null,
    private val opensWebLinks: Boolean = true,
) {
    val keys = CopyOnWriteArrayList<Int>()
    val links = CopyOnWriteArrayList<String>()
    val texts = LinkedBlockingQueue<Triple<Int, Int, String>>()
    val pings = LinkedBlockingQueue<Int>()
    private var level = volume ?: 0
    private var muted = false

    private fun SSLSocket.sendVolume() = transmit {
        message(50) {
            int(6, max)
            int(7, level)
            int(8, if (muted) 1 else 0)
        }
    }

    private fun SSLSocket.sendFrontApp(app: String?) = transmit {
        message(20) {
            message(1) { int(1, 4); if (app != null) string(12, app) }
            message(2) { int(1, 9) }
        }
    }

    private fun SSLSocket.sendPower() = transmit { message(40) { int(1, if (powered) 1 else 0) } }

    fun run(socket: SSLSocket) {
        socket.transmit { message(1) { int(1, 623) } }
        checkNotNull(socket.receive()?.message(1))
        socket.transmit { message(2) { } }
        checkNotNull(socket.receive()?.message(2))
        socket.sendPower()
        if (volume != null) socket.sendVolume()
        socket.transmit { message(8) { int(1, 77) } }
        socket.transmit { message(22) { message(2) { int(1, 9) } } }
        socket.sendFrontApp(frontApp)
        while (true) {
            val message = socket.receive() ?: return
            message.message(9)?.let { pings.put(it.int(1)) }
            message.message(90)?.let {
                val link = it.string(1)
                links += link
                // Tivi chua cho YouTube nhan link web thi link https khong dua toi YouTube.
                val isYouTube = link.startsWith("vnd.youtube") || (opensWebLinks && link.startsWith("https://www.youtube.com"))
                if (frontApp != null && isYouTube) socket.sendFrontApp("com.google.android.youtube.tv")
            }
            message.message(21)?.let { edit ->
                val text = edit.message(3)!!.message(2)!!.string(3)
                texts.put(Triple(edit.int(1), edit.int(2), text))
            }
            message.message(10)?.let { inject ->
                val key = inject.int(1)
                keys += key
                when (key) {
                    24, 25 -> { level = (level + if (key == 24) 1 else -1).coerceIn(0, max); if (volume != null) socket.sendVolume() }
                    164 -> { muted = !muted; socket.sendVolume() }
                    26 -> if (obeysPower) { powered = !powered; socket.sendPower() }
                    else -> Unit
                }
            }
        }
    }
}

class AndroidTvTest {
    private val closers = mutableListOf<AutoCloseable>()
    private val phone = newIdentity()

    @AfterTest fun cleanUp() = closers.forEach { runCatching { it.close() } }

    private fun fake(trustPhone: Boolean = true, session: (SSLSocket) -> Unit) =
        FakeAndroidTv(trustPhone).serve(session).also { closers += it }

    private suspend fun connect(tv: FakeAndroidTv, pin: String = pinOf(tv.certificate.certificate)): AndroidTv {
        val connection = AndroidTvConnection.open("127.0.0.1", Credentials(phone.encode(), pin), port = tv.port)
        closers += AutoCloseable { connection.close() }
        return AndroidTv(connection)
    }

    private suspend fun eventually(check: () -> Boolean) {
        repeat(100) { if (check()) return; delay(20) }
        error("Dieu kien khong xay ra")
    }

    @Test fun `protobuf keeps known fields and skips unknown ones`() {
        val data = ProtoWriter().apply {
            int(1, 300)
            string(2, "xin chào")
            message(99) { int(1, 1) }
        }.toByteArray()
        val parsed = ProtoMessage.parse(data)
        assertEquals(300, parsed.int(1))
        assertEquals("xin chào", parsed.string(2))
        assertNull(parsed.message(3))
        assertNotNull(parsed.message(99))
    }

    @Test fun `protobuf rejects truncated and oversized frames`() {
        assertFailsWith<IOException> { ByteArrayInputStream(byteArrayOf(5, 1, 2)).readFrame() }
        assertFailsWith<IOException> { ByteArrayInputStream(byteArrayOf(-1, -1, -1, 15)).readFrame() }
        assertFailsWith<IOException> { ProtoMessage.parse(byteArrayOf(0x12, 50, 1)) }
        assertNull(ByteArrayInputStream(ByteArray(0)).readFrame())
    }

    @Test fun `session answers ping and reports power and volume`() = runBlocking {
        val script = RemoteScript()
        val tv = connect(fake { script.run(it) })
        assertEquals(77, script.pings.poll(3, TimeUnit.SECONDS))
        assertEquals(true, tv.isOn())
        assertEquals(Volume(5, false), tv.volume())
    }

    @Test fun `volume is reached one step at a time and clamped to the tv maximum`() = runBlocking {
        val script = RemoteScript()
        val tv = connect(fake { script.run(it) })
        tv.setVolume(8)
        assertEquals(Volume(8, false), tv.volume())
        assertEquals(listOf(24, 24, 24), script.keys.toList())
        tv.setVolume(90)
        assertEquals(Volume(15, false), tv.volume())
        tv.changeVolume(-3)
        assertEquals(Volume(12, false), tv.volume())
    }

    @Test fun `mute key is only sent when the state has to change`() = runBlocking {
        val script = RemoteScript()
        val tv = connect(fake { script.run(it) })
        tv.setMute(false)
        tv.setMute(true)
        tv.setMute(true)
        assertEquals(listOf(164), script.keys.toList())
        assertEquals(Volume(5, true), tv.volume())
    }

    @Test fun `mute is not toggled blindly when a soundbar owns the volume`() = runBlocking {
        val script = RemoteScript(max = 0, volume = 0)
        val tv = connect(fake { script.run(it) })
        tv.setMute(false)
        assertEquals(emptyList(), script.keys.toList())
        assertNull(tv.volume())
    }

    @Test fun `a session that has gone quiet is not trusted`() = runBlocking {
        val script = RemoteScript()
        val server = fake { script.run(it) }
        val connection = AndroidTvConnection.open("127.0.0.1", Credentials(phone.encode(), pinOf(server.certificate.certificate)), port = server.port)
        closers += AutoCloseable { connection.close() }
        val tv = AndroidTv(connection, staleAfterMs = 300)
        delay(600)
        assertFailsWith<IOException> { tv.isOn() }
        Unit
    }

    @Test fun `tv without volume report still steps but refuses an exact level`() = runBlocking {
        val script = RemoteScript(volume = null)
        val tv = connect(fake { script.run(it) })
        assertNull(tv.volume())
        tv.changeVolume(2)
        eventually { script.keys.toList() == listOf(24, 24) }
        assertFailsWith<IOException> { tv.setVolume(3) }
        Unit
    }

    @Test fun `power off never sends a key to a tv that is already off`() = runBlocking {
        val script = RemoteScript(powered = false)
        val tv = connect(fake { script.run(it) })
        tv.powerOff()
        assertEquals(emptyList(), script.keys.toList())
        tv.powerOn()
        tv.powerOn()
        assertEquals(listOf(26), script.keys.toList())
        tv.powerOff()
        assertEquals(listOf(26, 26), script.keys.toList())
        assertEquals(false, tv.isOn())
    }

    @Test fun `an unanswered power key drops the session instead of toggling twice`() = runBlocking {
        val script = RemoteScript(obeysPower = false)
        val tv = connect(fake { script.run(it) })
        assertFailsWith<IOException> { tv.powerOff() }
        assertFailsWith<IOException> { tv.powerOff() }
        assertEquals(listOf(26), script.keys.toList())
    }

    @Test fun `apps youtube and text use the expected messages`() = runBlocking {
        val script = RemoteScript()
        val tv = connect(fake { script.run(it) })
        tv.launch("com.netflix.ninja")
        tv.launch("vn.vtv.vtvgotv")
        tv.launchYouTubeVideo("jNQXAC9IVRw")
        eventually { script.links.size == 3 }
        assertEquals(
            listOf("netflix://", "market://details?id=vn.vtv.vtvgotv", "https://www.youtube.com/watch?v=jNQXAC9IVRw"),
            script.links.toList(),
        )
        // Hai so cua o nhap chu lay tu tin tivi gui truoc do.
        assertEquals(Volume(5, false), tv.volume())
        delay(200)
        tv.insertText("nhạc trẻ")
        assertEquals(Triple(4, 9, "nhạc trẻ"), script.texts.poll(3, TimeUnit.SECONDS))
        tv.press("ENTER")
        tv.press("HOME")
        eventually { script.keys.toList() == listOf(23, 3) }
        assertFailsWith<IOException> { tv.press("RED") }
        assertFailsWith<IOException> { tv.switchInput("HDMI_2") }
        Unit
    }

    @Test fun `a video link the tv sends elsewhere is sent again in youtube's own form`() = runBlocking {
        val script = RemoteScript(frontApp = "launcher", opensWebLinks = false)
        val tv = connect(fake { script.run(it) })
        delay(200)
        tv.launchYouTubeVideo("jNQXAC9IVRw")
        tv.launchYouTubeVideo("dQw4w9WgXcQ")
        eventually { script.links.size == 3 }
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=jNQXAC9IVRw",
                "vnd.youtube://www.youtube.com/watch?v=jNQXAC9IVRw",
                "vnd.youtube://www.youtube.com/watch?v=dQw4w9WgXcQ",
            ),
            script.links.toList(),
        )
    }

    @Test fun `a video link that reaches youtube is sent only once`() = runBlocking {
        val script = RemoteScript(frontApp = "launcher")
        val tv = connect(fake { script.run(it) })
        delay(200)
        tv.launchYouTubeVideo("jNQXAC9IVRw")
        delay(200)
        assertEquals(listOf("https://www.youtube.com/watch?v=jNQXAC9IVRw"), script.links.toList())
    }

    @Test fun `a video picked while youtube is already open uses youtube's own form`() = runBlocking {
        val script = RemoteScript(frontApp = "com.google.android.youtube.tv", opensWebLinks = false)
        val tv = connect(fake { script.run(it) })
        delay(200)
        tv.launchYouTubeVideo("jNQXAC9IVRw")
        eventually { script.links.size == 1 }
        assertEquals(listOf("vnd.youtube://www.youtube.com/watch?v=jNQXAC9IVRw"), script.links.toList())
    }

    @Test fun `once a web link has worked later videos keep using it`() = runBlocking {
        val script = RemoteScript(frontApp = "launcher")
        val tv = connect(fake { script.run(it) })
        delay(200)
        tv.launchYouTubeVideo("jNQXAC9IVRw")
        tv.launchYouTubeVideo("dQw4w9WgXcQ")
        eventually { script.links.size == 2 }
        assertEquals(
            listOf("https://www.youtube.com/watch?v=jNQXAC9IVRw", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            script.links.toList(),
        )
    }

    @Test fun `a tv with another certificate is rejected as the wrong tv`() {
        val tv = fake { RemoteScript().run(it) }
        val error = assertFailsWith<IOException> { runBlocking { connect(tv, pin = "0".repeat(64)) } }
        assertNotNull(generateSequence<Throwable>(error) { it.cause }.firstOrNull { it is WrongTvException })
    }

    @Test fun `voice names find the android apps`() {
        val found = listOf("yutup", "netflix", "vtv", "tv360", "vieon", "fpt play")
            .map { AppMatcher.find(it, ANDROID_APPS)?.title }
        assertEquals(listOf("YouTube", "Netflix", "VTVGo", "TV360", "VieON", "FPT Play"), found)
    }

    @Test fun `a tv that forgot the phone asks for pairing again`() {
        val tv = fake(trustPhone = false) { RemoteScript().run(it) }
        assertFailsWith<TvRefusedException> { runBlocking { connect(tv) } }
    }

    /** Doc mot goi ghep doi va tra ve truong mong doi. */
    private fun SSLSocket.pairingStep(field: Int): ProtoMessage {
        val message = checkNotNull(receive())
        check(message.int(1) == 2 && message.int(2) == 200) { "sai phien ban hoac trang thai" }
        return checkNotNull(message.message(field)) { "thieu truong $field" }
    }

    private fun SSLSocket.pairingReply(field: Int) = transmit {
        int(1, 2)
        int(2, 200)
        message(field) { }
    }

    /** Ma ma tivi se hien, tinh nguoc tu khoa cua hai ben. */
    private fun codeFor(phoneKey: RSAPublicKey, tvKey: RSAPublicKey, tail: String): Pair<String, ByteArray> {
        for (head in 0..255) {
            val code = "%02X".format(head) + tail
            val secret = runCatching { pairingSecret(phoneKey, tvKey, code) }.getOrNull()
            if (secret != null) return code to secret
        }
        error("Khong tim duoc ma cho duoi $tail")
    }

    /** Tivi xoa chung chi cu trung ten khi ghep may moi, nen hai dien thoai khong duoc trung ten. */
    @Test fun `every phone gets its own certificate name`() {
        assertNotEquals(newIdentity().certificate.subjectX500Principal, newIdentity().certificate.subjectX500Principal)
    }

    @Test fun `pairing secret follows the reference formula`() {
        val tvKey = HeldCertificate.Builder().rsa2048().build().certificate.publicKey as RSAPublicKey
        val phoneKey = phone.certificate.publicKey as RSAPublicKey
        fun trimmed(bytes: ByteArray) = bytes.dropWhile { it == 0.toByte() }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(phoneKey, tvKey).forEach {
            digest.update(trimmed(it.modulus.toByteArray()))
            digest.update(byteArrayOf(1, 0, 1))
        }
        digest.update(byteArrayOf(0x12, 0x34))
        val expected = digest.digest()
        val code = "%02X1234".format(expected[0].toInt() and 0xFF)
        assertContentEquals(expected, pairingSecret(phoneKey, tvKey, code.lowercase()))
    }

    /** Khoa dai hon cho phep ke xau gia khoa trong ham bam ghep doi (hai so noi lien nhau). */
    @Test fun `pairing refuses a tv key that is not 2048 bit`() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
        val long = HeldCertificate.Builder().commonName("atv-test").keyPair(keys).build()
        val tv = FakeAndroidTv(certificate = long).serve { }.also { closers += it }
        val error = assertFailsWith<IOException> { runBlocking { AndroidTvPairing.start("127.0.0.1", port = tv.port) } }
        assertEquals("Tivi dùng loại khóa không hỗ trợ", error.message)
    }

    @Test fun `pairing sends the secret only after a correct code`() = runBlocking {
        val secrets = LinkedBlockingQueue<ByteArray>()
        val tv = fake { socket ->
            socket.pairingStep(10)
            socket.pairingReply(11)
            socket.pairingStep(20)
            socket.pairingReply(20)
            socket.pairingStep(30)
            socket.pairingReply(31)
            secrets.put(socket.pairingStep(40).bytes(1)!!)
            socket.pairingReply(41)
        }
        val pairing = AndroidTvPairing.start("127.0.0.1", port = tv.port)
        eventually { tv.phoneCertificate != null }
        val (code, secret) = codeFor(
            tv.phoneCertificate!!.publicKey as RSAPublicKey,
            tv.certificate.certificate.publicKey as RSAPublicKey,
            "ABCD",
        )
        val typo = "%02X".format((code.take(2).toInt(16) + 1) % 256) + code.drop(2)
        assertFailsWith<WrongCodeException> { pairing.finish("12") }
        assertFailsWith<WrongCodeException> { pairing.finish(typo) }
        assertNull(secrets.poll())

        val credentials = pairing.finish(code)
        assertContentEquals(secret, secrets.poll(3, TimeUnit.SECONDS))
        assertEquals(pinOf(tv.certificate.certificate), credentials.pin)
        assertEquals(tv.phoneCertificate, HeldCertificate.decode(credentials.clientKey).certificate)
    }
}
