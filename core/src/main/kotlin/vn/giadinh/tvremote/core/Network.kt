package vn.giadinh.tvremote.core

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val SCAN_TIMEOUT_MS = 800
private const val SCAN_PARALLELISM = 64

object Network {
    /** Cac dia chi cung mang /24 voi may nay, tru chinh no. */
    fun neighbours(ownIp: String): List<String> {
        val prefix = ownIp.substringBeforeLast('.', "")
        if (!isPrivateIpv4(ownIp)) return emptyList()
        return (1..254).map { "$prefix.$it" }.filter { it != ownIp }
    }

    /** Chi cho phep dia chi trong mang nha, tranh go nham ra Internet. */
    fun isPrivateIpv4(ip: String): Boolean {
        val parts = ip.split('.').map { p -> p.takeIf { it.length in 1..3 && it.all(Char::isDigit) }?.toInt() ?: return false }
        if (parts.size != 4 || parts.any { it > 255 }) return false
        return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) || (parts[0] == 172 && parts[1] in 16..31)
    }

    suspend fun findOpen(
        hosts: List<String>,
        port: Int = TV_PORT,
        sockets: SocketFactory = SocketFactory.getDefault(),
        timeoutMs: Int = SCAN_TIMEOUT_MS,
    ): List<String> = coroutineScope {
        val gate = Semaphore(SCAN_PARALLELISM)
        hosts.map { host -> async(Dispatchers.IO) { gate.withPermit { host.takeIf { accepts(it, port, sockets, timeoutMs) } } } }
            .awaitAll().filterNotNull()
    }

    private fun accepts(host: String, port: Int, sockets: SocketFactory, timeoutMs: Int): Boolean = try {
        sockets.createSocket().use { it.connect(InetSocketAddress(host, port), timeoutMs); true }
    } catch (_: IOException) {
        false
    }

    fun magicPacket(mac: String): ByteArray {
        val bytes = mac.split(':', '-').map { it.toInt(16).toByte() }.toByteArray()
        require(bytes.size == 6) { "MAC khong hop le" }
        return ByteArray(6) { -1 } + ByteArray(16 * 6) { bytes[it % 6] }
    }

    /** Gui goi danh thuc toi tung MAC. Tivi phai cho phep bat qua Wi-Fi thi moi len. */
    suspend fun wake(macs: List<String>, subnetBroadcast: String?, bind: (DatagramSocket) -> Unit = {}) =
        withContext(Dispatchers.IO) {
            DatagramSocket().use { socket ->
                bind(socket)
                socket.broadcast = true
                val targets = listOfNotNull("255.255.255.255", subnetBroadcast).map(InetAddress::getByName)
                macs.map(::magicPacket).forEach { data ->
                    targets.forEach { socket.send(DatagramPacket(data, data.size, it, 9)) }
                }
            }
        }
}
