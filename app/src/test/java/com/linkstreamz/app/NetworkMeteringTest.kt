package com.linkstreamz.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkMeteringTest {

    private fun isMobileData(
        hasInternet: Boolean = true,
        isWifi: Boolean = false,
        isEthernet: Boolean = false,
        isBluetooth: Boolean = false,
        isCellular: Boolean = false,
        isNotMetered: Boolean = true,
    ) = NetworkMetering.isMobileData(
        hasInternet = hasInternet,
        isWifi = isWifi,
        isEthernet = isEthernet,
        isBluetooth = isBluetooth,
        isCellular = isCellular,
        isNotMetered = isNotMetered,
    )

    @Test
    fun `wifi is never mobile data`() {
        assertFalse(isMobileData(isWifi = true, isNotMetered = true))
    }

    @Test
    fun `wifi marked as metered is still not mobile data`() {
        // Regression: Wi-Fi marked metered (hotspot, captive portal, user toggle)
        // lost NET_CAPABILITY_NOT_METERED and used to trigger the mobile warning.
        assertFalse(isMobileData(isWifi = true, isNotMetered = false))
    }

    @Test
    fun `ethernet is not mobile data`() {
        assertFalse(isMobileData(isEthernet = true, isNotMetered = false))
    }

    @Test
    fun `bluetooth tethering is not mobile data`() {
        assertFalse(isMobileData(isBluetooth = true, isNotMetered = false))
    }

    @Test
    fun `cellular is mobile data`() {
        assertTrue(isMobileData(isCellular = true, isNotMetered = false))
    }

    @Test
    fun `cellular transport wins over a metered flag`() {
        assertTrue(isMobileData(isCellular = true, isNotMetered = true))
    }

    @Test
    fun `merged wifi and cellular network prefers wifi`() {
        assertFalse(isMobileData(isWifi = true, isCellular = true, isNotMetered = false))
    }

    @Test
    fun `no internet is not mobile data`() {
        assertFalse(isMobileData(hasInternet = false, isCellular = true, isNotMetered = false))
    }

    @Test
    fun `unknown metered transport is mobile data`() {
        assertTrue(isMobileData(isNotMetered = false))
    }

    @Test
    fun `unknown unmetered transport is not mobile data`() {
        assertFalse(isMobileData(isNotMetered = true))
    }
}
