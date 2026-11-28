package com.vpnhotspot.share.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Watches for a VPN network (created by any third-party VPN app) that applies to this app.
 *
 * Android only reports a VPN network to an app when that VPN actually routes the app's
 * traffic, so if a VPN uses split tunnelling and excludes VPN Hotspot, it shows as
 * "not connected" here. That is correct: we can only share a VPN that covers us.
 */
class VpnMonitor(context: Context) {

    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val networks = LinkedHashSet<Network>()
    private val _vpn = MutableStateFlow<Network?>(null)

    /** The current VPN network, or null when no VPN routes this app. */
    val vpnNetwork: StateFlow<Network?> = _vpn

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            synchronized(networks) { networks.add(network) }
            publish()
        }

        override fun onLost(network: Network) {
            synchronized(networks) { networks.remove(network) }
            publish()
        }
    }

    private var registered = false

    fun start() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            .build()
        cm.registerNetworkCallback(request, callback)
        registered = true
    }

    private fun publish() {
        val current = synchronized(networks) { networks.lastOrNull() }
        _vpn.value = current
    }

    /** Re-checks that [network] is still alive and still a VPN. */
    fun isStillVpn(network: Network?): Boolean {
        if (network == null) return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    /** Non-VPN networks with internet (Wi-Fi / mobile data): used to measure the ISP IP. */
    @Suppress("DEPRECATION")
    fun directNetworks(): List<Network> = cm.allNetworks.filter { n ->
        val caps = cm.getNetworkCapabilities(n) ?: return@filter false
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI_AWARE)
    }

    /** Human-readable name for the VPN network's transport (for the dashboard). */
    fun describe(network: Network?): String? {
        network ?: return null
        val lp = cm.getLinkProperties(network) ?: return "VPN"
        return lp.interfaceName?.let { "VPN ($it)" } ?: "VPN"
    }
}
