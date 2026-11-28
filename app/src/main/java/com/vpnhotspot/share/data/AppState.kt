package com.vpnhotspot.share.data

/** Result of comparing the public IP seen through the VPN with the direct (ISP) IP. */
sealed interface IpStatus {
    data object Unknown : IpStatus
    data object Checking : IpStatus

    /**
     * Traffic sent over the VPN network exits from [vpnIp].
     * [directIp] is the ISP address when it could be measured (null if the VPN blocks
     * bypass, which is normal for "block connections without VPN" / lockdown mode).
     */
    data class Verified(val vpnIp: String, val directIp: String?, val checkedAt: Long) : IpStatus

    /** The VPN network exits with the same IP as the direct connection: not protecting. */
    data class Leak(val ip: String) : IpStatus

    data class Failed(val reason: String) : IpStatus
}

enum class Phase {
    IDLE,
    STARTING,
    SHARING,
    /** VPN dropped: the proxy is stopped (no traffic flows), waiting for the VPN to return. */
    PAUSED_VPN_LOST,
    STOPPING,
}

data class ClientDevice(val name: String, val address: String)

data class SharingState(
    val phase: Phase = Phase.IDLE,
    val statusText: String = "",
    val ssid: String? = null,
    val password: String? = null,
    val hostIp: String? = null,
    val proxyPort: Int = 0,
    /** Devices joined to the Wi-Fi Direct group (as reported by Android). */
    val wifiClients: List<ClientDevice> = emptyList(),
    /** IPs that used the proxy recently, i.e. are actually sharing the VPN. */
    val proxyClients: Set<String> = emptySet(),
    val activeConnections: Int = 0,
    /** Last error or warning for the user, cleared on next start. */
    val message: String? = null,
) {
    val hotspotOn: Boolean get() = phase == Phase.SHARING || phase == Phase.PAUSED_VPN_LOST
    val connectedCount: Int get() = maxOf(wifiClients.size, proxyClients.size)
}

/** State of "Join hotspot" (client) mode on a device that connects to a sharing phone. */
sealed interface ClientState {
    data class Idle(val message: String? = null) : ClientState
    data class Connecting(val step: String) : ClientState
    data class Connected(
        val host: String,
        val port: Int,
        val exitIp: String? = null,
        val txBytes: Long = 0,
        val rxBytes: Long = 0,
    ) : ClientState
}
