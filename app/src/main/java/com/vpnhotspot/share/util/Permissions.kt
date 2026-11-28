package com.vpnhotspot.share.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat

object Permissions {
    /** Permissions needed to create the Wi-Fi Direct hotspot (and show notifications). */
    fun required(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun missing(context: Context): List<String> = required().filter {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    /** Missing permissions without which the hotspot cannot start. */
    fun criticalMissing(context: Context): List<String> =
        missing(context).filter { it != Manifest.permission.POST_NOTIFICATIONS }

    fun isWifiOn(context: Context): Boolean =
        context.getSystemService(WifiManager::class.java)?.isWifiEnabled == true

    /** Android 10–12 need Location turned on for Wi-Fi Direct. */
    fun needsLocationOn(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return false
        val lm = context.getSystemService(LocationManager::class.java) ?: return false
        return !lm.isLocationEnabled
    }
}
