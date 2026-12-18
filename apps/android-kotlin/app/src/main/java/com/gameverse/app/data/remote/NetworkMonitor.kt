package com.gameverse.app.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Transport of the default network, coarse on purpose. */
enum class NetworkTransport { NONE, WIFI, CELLULAR, ETHERNET, VPN, OTHER }

/**
 * Snapshot of the default network for weak-network decisions
 * (e.g. "defer a large delta download while metered", "show offline
 * instead of spinning", "resume downloads when connectivity returns").
 *
 * [isOnline] means the default network claims internet capability.
 * [isValidated] is the stronger signal (Android actually reached the
 * internet — false behind a captive portal); callers that must not
 * waste a request should check both, callers that merely hint UI can
 * use [isOnline] alone. [isMetered] mirrors
 * `ConnectivityManager.isActiveNetworkMetered`: true on most mobile
 * data and on Wi-Fi the user marked as metered.
 */
data class NetworkState(
    val isOnline: Boolean,
    val isMetered: Boolean,
    val isValidated: Boolean,
    val transport: NetworkTransport,
) {
    companion object {
        val OFFLINE =
            NetworkState(
                isOnline = false,
                isMetered = false,
                isValidated = false,
                transport = NetworkTransport.NONE,
            )
    }
}

/**
 * Pure capability-to-state mapping, split out so unit tests can cover
 * the decisions without Android framework objects.
 */
object NetworkStateMapping {
    fun fromCapabilities(
        hasInternet: Boolean,
        notMetered: Boolean,
        validated: Boolean,
        transports: Set<NetworkTransport>,
    ): NetworkState {
        if (!hasInternet) return NetworkState.OFFLINE
        // A VPN rides on top of a physical transport; report the
        // physical one when known, it is what determines metering.
        val transport =
            when {
                NetworkTransport.WIFI in transports -> NetworkTransport.WIFI
                NetworkTransport.ETHERNET in transports -> NetworkTransport.ETHERNET
                NetworkTransport.CELLULAR in transports -> NetworkTransport.CELLULAR
                NetworkTransport.VPN in transports -> NetworkTransport.VPN
                else -> NetworkTransport.OTHER
            }
        return NetworkState(
            isOnline = true,
            isMetered = !notMetered,
            isValidated = validated,
            transport = transport,
        )
    }
}

/**
 * Connectivity as a [StateFlow]. Integration hook (not wired here):
 * the app state holder should own one monitor for the process,
 * [start] it once, and expose [state] to screens/download code.
 */
interface NetworkMonitor {
    val state: StateFlow<NetworkState>

    /** Idempotent. Registers the default-network callback. */
    fun start()

    /** Idempotent. Unregisters; [state] keeps its last value. */
    fun stop()

    /** Fresh synchronous snapshot (also refreshes [state]). */
    fun current(): NetworkState
}

/**
 * [ConnectivityManager] implementation. Needs
 * `android.permission.ACCESS_NETWORK_STATE`, which the manifest
 * already declares. `registerDefaultNetworkCallback` is API 24+ and
 * minSdk is 24, so no version branch is required.
 *
 * Callbacks arrive on a binder thread; [MutableStateFlow] updates are
 * thread-safe and conflated, so a flapping network cannot flood
 * collectors. The monitor holds only the application context.
 */
class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val connectivityManager =
        context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val mutableState = MutableStateFlow(snapshot())
    override val state: StateFlow<NetworkState> = mutableState.asStateFlow()

    @Volatile
    private var registered = false

    private val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mutableState.value = snapshot()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                mutableState.value = stateFrom(networkCapabilities)
            }

            override fun onLost(network: Network) {
                // Another network may already be the default; re-read
                // rather than assuming offline.
                mutableState.value = snapshot()
            }

            override fun onUnavailable() {
                mutableState.value = NetworkState.OFFLINE
            }
        }

    @Synchronized
    override fun start() {
        if (registered) return
        mutableState.value = snapshot()
        try {
            connectivityManager.registerDefaultNetworkCallback(callback)
            registered = true
        } catch (e: RuntimeException) {
            // Registration can fail if the process holds too many
            // callbacks; stay usable as a polling monitor via
            // current() instead of crashing the shell.
            registered = false
        }
    }

    @Synchronized
    override fun stop() {
        if (!registered) return
        try {
            connectivityManager.unregisterNetworkCallback(callback)
        } catch (e: RuntimeException) {
            // Already unregistered by the system; nothing to undo.
        }
        registered = false
    }

    override fun current(): NetworkState {
        val fresh = snapshot()
        mutableState.value = fresh
        return fresh
    }

    private fun snapshot(): NetworkState {
        val network =
            connectivityManager.activeNetwork
                ?: return NetworkState.OFFLINE
        val capabilities =
            connectivityManager.getNetworkCapabilities(network)
                ?: return NetworkState.OFFLINE
        return stateFrom(capabilities)
    }

    private fun stateFrom(capabilities: NetworkCapabilities): NetworkState {
        val transports = mutableSetOf<NetworkTransport>()
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            transports += NetworkTransport.WIFI
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            transports += NetworkTransport.CELLULAR
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            transports += NetworkTransport.ETHERNET
        }
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            transports += NetworkTransport.VPN
        }
        return NetworkStateMapping.fromCapabilities(
            hasInternet =
                capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                ),
            notMetered =
                capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
                ),
            validated =
                capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                ),
            transports = transports,
        )
    }
}
