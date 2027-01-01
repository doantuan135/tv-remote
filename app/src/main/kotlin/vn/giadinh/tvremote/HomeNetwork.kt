package vn.giadinh.tvremote

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import vn.giadinh.tvremote.core.Network

/** Mang Wi-Fi nha. Gan thang vao Wi-Fi de VPN tren dien thoai khong lam lac duong toi tivi. */
class HomeNetwork private constructor(private val network: android.net.Network, val ip: String, val broadcast: String?) {
    val sockets get() = network.socketFactory
    fun bind(socket: java.net.DatagramSocket) = network.bindSocket(socket)

    companion object {
        @Suppress("DEPRECATION") // allNetworks: can liet ke dong bo, khong can theo doi thay doi.
        fun current(context: Context): HomeNetwork? {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            return manager.allNetworks.firstNotNullOfOrNull { network ->
                val caps = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
                val isLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (!isLan || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@firstNotNullOfOrNull null
                val ip = manager.getLinkProperties(network)?.linkAddresses
                    ?.firstNotNullOfOrNull { (it.address as? Inet4Address)?.hostAddress }
                    ?.takeIf(Network::isPrivateIpv4) ?: return@firstNotNullOfOrNull null
                HomeNetwork(network, ip, ip.substringBeforeLast('.') + ".255")
            }
        }
    }
}
