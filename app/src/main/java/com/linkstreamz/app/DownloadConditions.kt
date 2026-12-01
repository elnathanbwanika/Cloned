package com.linkstreamz.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File

object DownloadConditions {
    const val MOBILE_DATA_MESSAGE =
        "You are on mobile data. This download may use a lot of data."
    const val LOW_STORAGE_MESSAGE =
        "Not enough free storage to start this download. Free up space and try again."

    private const val MIN_FREE_BYTES = 300L * 1024L * 1024L

    /**
     * True only when the download would actually run over cellular data.
     *
     * Wi-Fi (including Wi-Fi the system marks as metered) and Ethernet are never
     * reported as mobile data, and a VPN tunnel is followed to the network
     * underneath it — otherwise the tunnel's capabilities (which usually lack
     * NET_CAPABILITY_NOT_METERED) made Wi-Fi look like mobile data.
     */
    fun isMetered(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = activeInternetCapabilities(manager) ?: return false
        return NetworkMetering.isMobileData(
            hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            isEthernet = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET),
            isBluetooth = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH),
            isCellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR),
            isNotMetered = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        )
    }

    /**
     * Capabilities of the network that actually carries traffic. When a VPN is
     * the active network, its capabilities describe the tunnel, not Wi-Fi or
     * cellular, so the underlying network is inspected instead.
     */
    private fun activeInternetCapabilities(manager: ConnectivityManager): NetworkCapabilities? {
        val active = manager.activeNetwork
        val activeCaps = active?.let { capabilitiesOf(manager, it) }
        if (activeCaps != null &&
            !activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        ) {
            return activeCaps
        }

        // VPN: use the connection the tunnel runs over (API 29+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activeCaps?.underlyingNetworks?.forEach { underlying ->
                val caps = capabilitiesOf(manager, underlying)
                if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    return caps
                }
            }
        }

        // Fallback (older APIs, or a tunnel that exposes no underlying network):
        // pick the best real, non-VPN internet network, preferring Wi-Fi/Ethernet.
        @Suppress("DEPRECATION")
        return manager.allNetworks
            .asSequence()
            .filter { it != active }
            .mapNotNull { capabilitiesOf(manager, it) }
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }
            .filter { !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            .minByOrNull { transportRank(it) }
    }

    private fun capabilitiesOf(manager: ConnectivityManager, network: Network): NetworkCapabilities? =
        runCatching { manager.getNetworkCapabilities(network) }.getOrNull()

    /** Lower rank wins when several real networks are available. */
    private fun transportRank(capabilities: NetworkCapabilities): Int = when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 0
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 1
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> 2
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 4
        else -> 3
    }

    fun hasLowStorage(context: Context): Boolean {
        val available = runCatching {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStorageDirectory() ?: File(context.filesDir, "..")
            StatFs(root.absolutePath).availableBytes
        }.getOrNull() ?: return false
        return available in 1 until MIN_FREE_BYTES
    }
}
