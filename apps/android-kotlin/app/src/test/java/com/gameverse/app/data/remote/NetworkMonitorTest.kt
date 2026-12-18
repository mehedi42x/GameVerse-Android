package com.gameverse.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure mapping only; the ConnectivityManager wrapper needs a device. */
class NetworkMonitorTest {
    @Test
    fun `no internet capability is offline regardless of transport`() {
        val state =
            NetworkStateMapping.fromCapabilities(
                hasInternet = false,
                notMetered = true,
                validated = false,
                transports = setOf(NetworkTransport.WIFI),
            )
        assertEquals(NetworkState.OFFLINE, state)
        assertFalse(state.isOnline)
    }

    @Test
    fun `wifi unmetered validated`() {
        val state =
            NetworkStateMapping.fromCapabilities(
                hasInternet = true,
                notMetered = true,
                validated = true,
                transports = setOf(NetworkTransport.WIFI),
            )
        assertTrue(state.isOnline)
        assertFalse(state.isMetered)
        assertTrue(state.isValidated)
        assertEquals(NetworkTransport.WIFI, state.transport)
    }

    @Test
    fun `cellular without not-metered is metered`() {
        val state =
            NetworkStateMapping.fromCapabilities(
                hasInternet = true,
                notMetered = false,
                validated = true,
                transports = setOf(NetworkTransport.CELLULAR),
            )
        assertTrue(state.isOnline)
        assertTrue(state.isMetered)
        assertEquals(NetworkTransport.CELLULAR, state.transport)
    }

    @Test
    fun `captive portal is online but not validated`() {
        val state =
            NetworkStateMapping.fromCapabilities(
                hasInternet = true,
                notMetered = true,
                validated = false,
                transports = setOf(NetworkTransport.WIFI),
            )
        assertTrue(state.isOnline)
        assertFalse(state.isValidated)
    }

    @Test
    fun `vpn reports physical transport when known`() {
        val overWifi =
            NetworkStateMapping.fromCapabilities(
                hasInternet = true,
                notMetered = true,
                validated = true,
                transports = setOf(NetworkTransport.VPN, NetworkTransport.WIFI),
            )
        assertEquals(NetworkTransport.WIFI, overWifi.transport)

        val vpnOnly =
            NetworkStateMapping.fromCapabilities(
                hasInternet = true,
                notMetered = false,
                validated = true,
                transports = setOf(NetworkTransport.VPN),
            )
        assertEquals(NetworkTransport.VPN, vpnOnly.transport)
        assertTrue(vpnOnly.isMetered)
    }
}
