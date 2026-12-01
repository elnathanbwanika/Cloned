package com.linkstreamz.app

/**
 * Decides whether the current connection is *mobile data*.
 *
 * The old check relied on [android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED]
 * alone. That flag is also absent when a VPN tunnel is active and when Wi-Fi is
 * marked as metered (captive portals, hotel/public hotspots, or the user's own
 * "metered network" toggle), so the app warned "You are on mobile data" while
 * the phone was on Wi-Fi.
 *
 * The transport is authoritative: only a cellular connection is mobile data.
 * Metered Wi-Fi is still Wi-Fi and must not produce a mobile-data warning.
 */
object NetworkMetering {

    fun isMobileData(
        hasInternet: Boolean,
        isWifi: Boolean,
        isEthernet: Boolean,
        isBluetooth: Boolean,
        isCellular: Boolean,
        isNotMetered: Boolean,
    ): Boolean {
        if (!hasInternet) return false
        // A physical non-cellular transport always wins (also covers merged
        // networks that report Wi-Fi and cellular at the same time).
        if (isWifi || isEthernet || isBluetooth) return false
        if (isCellular) return true
        // Unknown transport (e.g. a tunnel we could not unwrap): trust the flag.
        return !isNotMetered
    }
}
