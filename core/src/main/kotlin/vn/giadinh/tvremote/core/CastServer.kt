package vn.giadinh.tvremote.core

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** May chu HTTP cuc bo phat luong hinh MJPEG sang trinh duyet tivi LG qua Wi-Fi nha. */
class CastServer(port: Int = 0) {
    private val server = ServerSocket(port)
    private val executor = Executors.newCachedThreadPool()
    private val running = AtomicBoolean(true)
    private val clients = CopyOnWriteArrayList<Socket>()
    private val latestFrame = AtomicReference<ByteArray?>(null)
    private val frameSeq = AtomicLong(0L)
    private val frameLock = ReentrantLock()
    private val frameReady = frameLock.newCondition()

    val port: Int get() = server.localPort
    val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun urlFor(hostIp: String): String = "http://$hostIp:$port/cast/$token"

    fun start() {
        executor.execute {
            while (running.get()) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                clients += client
                executor.execute { handle(client) }
            }
        }
    }

    fun pushFrame(jpeg: ByteArray) {
        latestFrame.set(jpeg)
        frameSeq.incrementAndGet()
        frameLock.withLock { frameReady.signalAll() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        frameLock.withLock { frameReady.signalAll() }
        try { server.close() } catch (_: Exception) {}
        clients.forEach { try { it.close() } catch (_: Exception) {} }
        clients.clear()
        executor.shutdownNow()
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
            val requestLine = reader.readLine() ?: return
            // Doc bo phan header HTTP.
            while (true) {
                val line = reader.readLine()
                if (line.isNullOrEmpty()) break
            }
            val parts = requestLine.split(' ')
            if (parts.size < 2 || parts[0] != "GET") {
                writeStatus(socket.getOutputStream(), "405 Method Not Allowed")
                return
            }
            val path = parts[1].substringBefore('?')
            when (path) {
                "/cast/$token" -> servePage(socket.getOutputStream())
                "/stream/$token" -> serveStream(socket)
                else -> writeStatus(socket.getOutputStream(), "404 Not Found")
            }
        } catch (_: Exception) {
            // Trinh duyet tivi dong ket noi la binh thuong.
        } finally {
            clients.remove(socket)
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun servePage(out: OutputStream) {
        val html = """
            <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>Remote Tivi</title>
            <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}img{width:100vw;height:100vh;object-fit:contain;display:block}</style></head>
            <body><img id="s" src="/stream/$token" onerror="setTimeout(function(){s.src='/stream/$token?t='+Date.now()},1000)"></body></html>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${html.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.ISO_8859_1))
        out.write(html)
        out.flush()
    }

    private fun serveStream(socket: Socket) {
        socket.soTimeout = 0
        val out = socket.getOutputStream()
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
            "Cache-Control: no-store, no-cache\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.ISO_8859_1))
        out.flush()
        var lastSent = -1L
        while (running.get() && !socket.isClosed) {
            val frame = latestFrame.get()
            val seq = frameSeq.get()
            if (frame != null && seq != lastSent) {
                lastSent = seq
                val part = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n"
                out.write(part.toByteArray(Charsets.ISO_8859_1))
                out.write(frame)
                out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
                out.flush()
            } else {
                frameLock.withLock {
                    if (running.get() && frameSeq.get() == lastSent) {
                        frameReady.await(500, TimeUnit.MILLISECONDS)
                    }
                }
            }
        }
    }

    private fun writeStatus(out: OutputStream, status: String) {
        out.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }
}
