package vn.giadinh.tvremote.core

import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CastServerTest {
    @Test fun `serves cast page only with valid token and streams mjpeg frame`() {
        val server = CastServer(port = 0)
        server.start()
        try {
            val bad = URI("http://127.0.0.1:${server.port}/cast/wrong").toURL().openConnection() as HttpURLConnection
            assertEquals(404, bad.responseCode)
            bad.disconnect()

            val pageConn = URI(server.urlFor("127.0.0.1")).toURL().openConnection() as HttpURLConnection
            assertEquals(200, pageConn.responseCode)
            val html = pageConn.inputStream.bufferedReader().readText()
            assertTrue("/stream/${server.token}" in html)
            pageConn.disconnect()

            val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
            server.pushFrame(fakeJpeg)
            val streamConn = URI("http://127.0.0.1:${server.port}/stream/${server.token}").toURL().openConnection() as HttpURLConnection
            streamConn.readTimeout = 3000
            assertEquals(200, streamConn.responseCode)
            assertTrue(streamConn.contentType.contains("multipart/x-mixed-replace"))
            val chunk = ByteArray(128)
            val read = streamConn.inputStream.read(chunk)
            val head = String(chunk, 0, read, Charsets.ISO_8859_1)
            assertTrue("--frame" in head && "image/jpeg" in head)
            streamConn.disconnect()
        } finally {
            server.stop()
        }
    }
}
