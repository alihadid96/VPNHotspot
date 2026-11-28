package com.vpnhotspot.share

/**
 * ─────────────────────────────────────────────────────────────
 *  EDIT HERE: developer details shown on the About page.
 * ─────────────────────────────────────────────────────────────
 */
object AppConfig {
    const val APP_NAME = "VPN Hotspot – Share VPN"
    const val DEVELOPER_NAME = "Developer Name"
    const val DEVELOPER_EMAIL = "developer@example.com"
    const val DEVELOPER_WEBSITE = "https://github.com/alihadid96/VPNHotspot"
    const val DESCRIPTION =
        "A simple Android application designed to help users share VPN-protected " +
            "internet through a Wi-Fi hotspot without root access."

    /** Default proxy port that hotspot clients connect to. */
    const val DEFAULT_PROXY_PORT = 8282

    /** How often the public IP is re-verified while sharing (battery-friendly). */
    const val REVERIFY_INTERVAL_MS = 10 * 60 * 1000L
}
