package vn.giadinh.tvremote.core

import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

const val TV_PORT = 3001
private const val REPLY_TIMEOUT_MS = 6_000L
private const val PROMPT_TIMEOUT_MS = 60_000L

/** Thong tin can luu de lan sau noi lai. */
data class Credentials(val clientKey: String, val pin: String)

/** Tivi tu choi: sai khoa, nguoi dung bam "Khong", hoac thieu quyen. */
class TvRefusedException(message: String) : IOException(message)

/** Mot phien noi toi tivi qua giao thuc SSAP. */
class TvConnection private constructor(private val client: OkHttpClient, private val tls: PinnedTls) {
    private class Pending(val onPrompt: (() -> Boolean)?, val reply: CompletableDeferred<JsonObject> = CompletableDeferred())

    private val pending = ConcurrentHashMap<String, Pending>()
    private val nextId = AtomicInteger()
    private val inputLock = Mutex()
    private val opened = CompletableDeferred<Unit>()
    private lateinit var socket: WebSocket
    @Volatile private var inputSocket: WebSocket? = null

    @Volatile var isOpen = false
        private set

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            isOpen = true
            opened.complete(Unit)
        }
        override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            fail(IOException("Tivi đã ngắt kết nối"))
        }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            fail(t as? IOException ?: IOException(t))
    }

    private fun handle(text: String) {
        val message = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val id = message.text("id") ?: return
        val waiting = pending[id] ?: return
        val payload = message["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val isPrompt = waiting.onPrompt != null && message.text("type") == "response"
        when {
            message.text("type") == "error" ->
                waiting.reply.completeExceptionally(TvRefusedException(message.text("error") ?: "Tivi từ chối lệnh"))
            isPrompt -> if (!waiting.onPrompt()) {
                waiting.reply.completeExceptionally(TvRefusedException("Tivi đã quên điện thoại này. Hãy ghép đôi lại."))
            }
            (payload["returnValue"] as? JsonPrimitive)?.contentOrNull == "false" ->
                waiting.reply.completeExceptionally(TvRefusedException(payload.text("errorText") ?: "Tivi từ chối lệnh"))
            else -> waiting.reply.complete(payload)
        }
    }

    private fun fail(cause: IOException) {
        isOpen = false
        opened.completeExceptionally(cause)
        pending.values.forEach { it.reply.completeExceptionally(cause) }
    }

    private suspend fun send(type: String, uri: String?, payload: JsonObject, timeoutMs: Long, onPrompt: (() -> Boolean)? = null): JsonObject {
        val id = "r${nextId.incrementAndGet()}"
        val waiting = Pending(onPrompt)
        pending[id] = waiting
        val message = buildJsonObject {
            put("type", type)
            put("id", id)
            if (uri != null) put("uri", "ssap://$uri")
            put("payload", payload)
        }
        try {
            if (!isOpen || !socket.send(message.toString())) throw IOException("Mất kết nối với tivi")
            return withTimeout(timeoutMs) { waiting.reply.await() }
        } catch (e: TimeoutCancellationException) {
            throw IOException("Tivi không trả lời", e)
        } finally {
            pending.remove(id)
        }
    }

    suspend fun request(uri: String, payload: JsonObject = JsonObject(emptyMap())): JsonObject =
        send("request", uri, payload, REPLY_TIMEOUT_MS)

    /** Bam mot nut nhu tren remote, vi du "UP", "ENTER", "HOME". */
    suspend fun press(button: String) {
        require(button.all { it in 'A'..'Z' || it in '0'..'9' || it == '_' }) { "Ten nut khong hop le" }
        inputLock.withLock {
            val message = "type:button\nname:$button\n\n"
            if (inputSocket?.send(message) == true) return
            val path = request("com.webos.service.networkinput/getPointerInputSocket").text("socketPath")
                ?: throw IOException("Tivi không mở cổng remote")
            val fresh = openInput(path)
            inputSocket = fresh
            if (!fresh.send(message)) throw IOException("Không gửi được phím")
        }
    }

    private suspend fun openInput(path: String): WebSocket {
        val url = path.replaceFirst("wss://", "https://").toHttpUrlOrNull()
        if (!path.startsWith("wss://") || url == null || url.host != socket.request().url.host) throw IOException("Cổng remote không hợp lệ")
        val ready = CompletableDeferred<Unit>()
        val ws = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { ready.complete(Unit) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                ready.completeExceptionally(IOException(t))
                forget(webSocket)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                forget(webSocket)
            }
            private fun forget(webSocket: WebSocket) { if (inputSocket === webSocket) inputSocket = null }
        })
        try {
            withTimeout(REPLY_TIMEOUT_MS) { ready.await() }
        } catch (e: Exception) {
            ws.cancel()
            throw if (e is TimeoutCancellationException) IOException("Cổng remote không trả lời", e) else e
        }
        return ws
    }

    fun close() {
        isOpen = false
        inputSocket?.close(1000, null)
        if (::socket.isInitialized) socket.close(1000, null)
        client.dispatcher.executorService.shutdown()
    }

    companion object {
        /**
         * Noi va dang ky. [saved] = null la ghep doi moi: tivi hien hop hoi va goi [onPrompt].
         * Neu chung chi khong khop [saved], ket noi dut truoc khi khoa duoc gui di.
         */
        suspend fun open(
            host: String,
            saved: Credentials?,
            sockets: SocketFactory? = null,
            port: Int = TV_PORT,
            onPrompt: () -> Unit = {},
        ): Pair<TvConnection, Credentials> {
            val tls = PinnedTls(saved?.pin)
            val connection = TvConnection(tls.client(sockets), tls)
            try {
                val request = Request.Builder().url("https://$host:$port/").build()
                connection.socket = connection.client.newWebSocket(request, connection.listener)
                try {
                    withTimeout(REPLY_TIMEOUT_MS) { connection.opened.await() }
                } catch (e: TimeoutCancellationException) {
                    throw IOException("Không kết nối được tivi", e)
                }
                val reply = connection.send("register", null, registrationPayload(saved?.clientKey), PROMPT_TIMEOUT_MS) {
                    // Da co khoa ma tivi van hoi lai: bao ngay thay vi cho 60 giay.
                    if (saved == null) onPrompt()
                    saved == null
                }
                val key = reply.text("client-key") ?: saved?.clientKey ?: throw TvRefusedException("Tivi không cấp khóa")
                val pin = tls.seenPin ?: throw IOException("Không đọc được chứng chỉ")
                return connection to Credentials(key, pin)
            } catch (e: Exception) {
                connection.close()
                throw e
            }
        }
    }
}

internal fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
