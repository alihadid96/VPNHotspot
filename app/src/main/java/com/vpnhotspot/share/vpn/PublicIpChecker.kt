package com.vpnhotspot.share.vpn

import android.net.Network
import com.vpnhotspot.share.data.IpStatus
import java.net.HttpURLConnection
import java.net.URL

/**
 * Verifies that traffic sent over the VPN network really exits from a different public IP
 * than the direct (ISP) connection. Uses IPv4-only endpoints so both sides compare equally.
 * No data other than a plain HTTPS GET is sent to these services.
 */
object PublicIpChecker {

    private val ENDPOINTS = listOf(
        "https://api.ipify.org",
        "https://ipv4.icanhazip.com",
        "https://checkip.amazonaws.com",
    )

    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    /** Fetches the public IPv4 address as seen through [network], or null if unreachable. */
    fun fetchIp(network: Network, timeoutMs: Int = 7000): String? {
        for (endpoint in ENDPOINTS) {
            var conn: HttpURLConnection? = null
            try {
                conn = network.openConnection(URL(endpoint)) as HttpURLConnection
                conn.connectTimeout = timeoutMs
                conn.readTimeout = timeoutMs
                conn.useCaches = false
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", "VPNHotspot/1.0")
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                    if (isIpv4(text)) return text
                }
            } catch (_: Exception) {
                // try next endpoint
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    fun isIpv4(s: String): Boolean {
        val m = IPV4.matchEntire(s) ?: return false
        return m.groupValues.drop(1).all { it.toInt() in 0..255 }
    }

    /**
     * Full verification. Blocking: call from a background thread.
     *  - Verified: VPN exit IP measured and differs from ISP IP (or ISP IP unmeasurable).
     *  - Leak: VPN exit IP equals the ISP IP → the VPN is not actually carrying traffic.
     *  - Failed: could not reach any IP service through the VPN.
     */
    fun verify(vpn: Network, monitor: VpnMonitor): IpStatus {
        val vpnIp = fetchIp(vpn)
            ?: return IpStatus.Failed("Couldn't reach the internet through the VPN")
        // Measuring the ISP IP only works if the VPN allows bypass; failure here is normal.
        var directIp: String? = null
        for (n in monitor.directNetworks()) {
            directIp = fetchIp(n, timeoutMs = 4000)
            if (directIp != null) break
        }
        if (directIp != null && directIp == vpnIp) return IpStatus.Leak(vpnIp)
        return IpStatus.Verified(vpnIp, directIp, System.currentTimeMillis())
    }
}
