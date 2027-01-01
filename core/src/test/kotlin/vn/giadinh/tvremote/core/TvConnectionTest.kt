package vn.giadinh.tvremote.core

import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate

/** Tivi gia: tra loi dung cac goi SSAP can cho bai test. */
private class FakeTv(private val powerState: String = "Active", private val acceptPairing: Boolean = true, @Volatile var forgotKey: Boolean = false) {
    val received = CopyOnWriteArrayList<String>()
    private val certificate = HeldCertificate.Builder().commonName("LG_TV_test").build()
    val server: MockWebServer = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        repeat(3) { enqueue(MockResponse.Builder().webSocketUpgrade(listener()).build()) }
        start()
    }

    private fun listener() = object : WebSocketListener() {
        // Khong dap lai loi chao dong thi may chu gia se cho 5 giay moi bai test.
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        override fun onMessage(webSocket: WebSocket, text: String) {
            received += text
            val msg = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            val id = msg.text("id")
            fun reply(type: String, payload: String) = webSocket.send("""{"type":"$type","id":"$id","payload":$payload}""")
            when (msg.text("uri")) {
                null -> {
                    val hasKey = "client-key" in (msg["payload"] as Map<*, *>)
                    if (!hasKey || forgotKey) reply("response", """{"pairingType":"PROMPT","returnValue":true}""")
                    if (forgotKey) return
                    if (acceptPairing) reply("registered", """{"client-key":"new-key"}""")
                    else webSocket.send("""{"type":"error","id":"$id","error":"403 User denied access"}""")
                }
                "ssap://com.webos.service.tvpower/power/getPowerState" -> reply("response", """{"state":"$powerState","returnValue":true}""")
                "ssap://audio/getVolume" -> reply("response", """{"volume":10,"muted":false,"returnValue":true}""")
                "ssap://com.webos.service.networkinput/getPointerInputSocket" ->
                    reply("response", """{"socketPath":"wss://${server.hostName}:${server.port}/input","returnValue":true}""")
                "ssap://system/turnOff" -> webSocket.cancel()
                "ssap://tv/switchInput" -> reply("response", """{"returnValue":false,"errorText":"no such input"}""")
                else -> reply("response", """{"returnValue":true}""")
            }
        }
    }

    suspend fun open(saved: Credentials?, onPrompt: () -> Unit = {}) =
        TvConnection.open(server.hostName, saved, port = server.port, onPrompt = onPrompt)
}

class TvConnectionTest {
    private val closers = mutableListOf<() -> Unit>()
    private fun tv(power: String = "Active", accept: Boolean = true) = FakeTv(power, accept).also { closers += { it.server.close() } }
    @AfterTest fun cleanUp() = closers.forEach { runCatching(it).getOrElse { } }

    @Test fun `first pairing prompts and returns key and pin`() = runBlocking {
        var prompted = false
        val (connection, credentials) = tv().open(null) { prompted = true }
        connection.close()
        assertTrue(prompted)
        assertEquals("new-key", credentials.clientKey)
        assertEquals(64, credentials.pin.length)
    }

    @Test fun `denied pairing is reported`() {
        assertFailsWith<TvRefusedException> { runBlocking { tv(accept = false).open(null) } }
    }

    @Test fun `a forgotten key fails at once instead of waiting for the prompt`() {
        val fake = FakeTv().also { closers += { it.server.close() } }
        val credentials = runBlocking { fake.open(null).also { it.first.close() }.second }
        val error = assertFailsWith<TvRefusedException> { runBlocking { fake.apply { forgotKey = true }.open(credentials) } }
        assertTrue("ghép đôi lại" in error.message.orEmpty())
    }

    @Test fun `key is never sent to a device with another certificate`() {
        val stranger = tv()
        assertFailsWith<IOException> { runBlocking { stranger.open(Credentials("secret-key", "00".repeat(32))) } }
        assertTrue(stranger.received.isEmpty())
    }

    @Test fun `reads volume and presses buttons`() = runBlocking {
        val fake = tv()
        val tv = LgTv(fake.open(null).first)
        assertEquals(Volume(10, false), tv.volume())
        tv.press("UP")
        repeat(50) { if (fake.received.any { "name:UP" in it }) return@repeat else Thread.sleep(20) }
        assertTrue(fake.received.any { it == "type:button\nname:UP\n\n" })
        tv.close()
    }

    @Test fun `refused command becomes an error`() = runBlocking {
        val tv = LgTv(tv().open(null).first)
        assertFailsWith<TvRefusedException> { tv.switchInput("HDMI_9") }
        tv.close()
    }

    @Test fun `power off is skipped when already in standby`() = runBlocking {
        listOf("Active" to true, "Active Standby" to false, "Suspend" to false).forEach { (state, expected) ->
            val fake = tv(state)
            LgTv(fake.open(null).first).apply { powerOff(); close() }
            assertEquals(expected, fake.received.any { "system/turnOff" in it }, state)
        }
    }

    @Test fun `sends keyboard text and launches youtube video`() = runBlocking {
        val fake = tv()
        val tv = LgTv(fake.open(null).first)
        tv.insertText("nhạc bolero")
        tv.deleteCharacters(2)
        tv.sendEnterKey()
        tv.launchYouTubeVideo("dQw4w9WgXcQ")
        assertTrue(fake.received.any { "com.webos.service.ime/insertText" in it && "nhạc bolero" in it })
        assertTrue(fake.received.any { "com.webos.service.ime/deleteCharacters" in it && "\"count\":2" in it })
        assertTrue(fake.received.any { "com.webos.service.ime/sendEnterKey" in it })
        assertTrue(fake.received.any { "youtube.leanback.v4" in it && "\"contentId\":\"dQw4w9WgXcQ\"" in it })
        assertFailsWith<IllegalArgumentException> { tv.launchYouTubeVideo("not-valid") }
        tv.close()
    }

    @Test fun `network helpers`() {
        assertEquals(253, Network.neighbours("192.168.0.115").size)
        assertFalse("192.168.0.115" in Network.neighbours("192.168.0.115"))
        assertTrue(Network.neighbours("8.8.8.8").isEmpty())
        listOf("8.8.8.8", "192.168.0", "abc", "192.168.0.999", "172.32.0.1", "").forEach { assertFalse(Network.isPrivateIpv4(it), it) }
        val packet = Network.magicPacket("AC:F1:08:E6:47:10")
        assertEquals(102, packet.size)
        assertEquals(0xAC.toByte(), packet[6])
        assertEquals(0x10.toByte(), packet[101])
    }
}
