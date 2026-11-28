package com.vpnhotspot.share.hotspot

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import androidx.core.content.ContextCompat
import com.vpnhotspot.share.data.ClientDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.coroutines.resume

class HotspotException(message: String) : Exception(message)

/**
 * A Wi-Fi hotspot made with a Wi-Fi Direct "autonomous group". Supported for normal apps
 * (no root) since Android 10 with a custom name and password. Laptops, iPhones and other
 * phones see it as a regular WPA2 Wi-Fi network.
 *
 * Unlike the system hotspot, a Wi-Fi Direct group does NOT forward or NAT traffic, so
 * clients only reach the internet through our VPN-bound proxy – never around the VPN.
 */
@SuppressLint("MissingPermission") // permissions are checked by the UI before starting
class WifiDirectHotspot(
    private val context: Context,
    private val onChanged: (GroupInfo?) -> Unit,
) {
    data class GroupInfo(
        val ssid: String,
        val passphrase: String?,
        val ownerIp: InetAddress?,
        val clients: List<ClientDevice>,
    )

    private val manager: WifiP2pManager? = context.getSystemService(WifiP2pManager::class.java)
    private var channel: WifiP2pManager.Channel? = null
    private var receiverRegistered = false
    @Volatile private var active = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (!active) return
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state == WifiP2pManager.WIFI_P2P_STATE_DISABLED) onChanged(null)
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> refresh()
            }
        }
    }

    suspend fun start(networkName: String, passphrase: String, band: Int): GroupInfo {
        val mgr = manager ?: throw HotspotException("This device does not support Wi-Fi Direct")
        val ch = mgr.initialize(context, Looper.getMainLooper()) {
            if (active) onChanged(null)
        } ?: throw HotspotException("Wi-Fi Direct is unavailable. Turn Wi-Fi on and try again.")
        channel = ch
        active = true
        registerReceiver()

        // Clear any old group (ours or another app's) first.
        removeGroup()
        delay(300)

        val config = try {
            WifiP2pConfig.Builder()
                .setNetworkName(networkName)
                .setPassphrase(passphrase)
                .enablePersistentMode(false)
                .setGroupOperatingBand(band)
                .build()
        } catch (e: IllegalArgumentException) {
            throw HotspotException("Invalid hotspot name or password: ${e.message}")
        }

        var error = createGroup(ch, config)
        if (error == WifiP2pManager.BUSY) { // common right after Wi-Fi state changes
            removeGroup(); delay(1500)
            error = createGroup(ch, config)
        }
        if (error != null) throw HotspotException(reasonText(error))

        val info: GroupInfo? = withTimeoutOrNull(20_000L) {
            var g: GroupInfo? = currentInfo()
            while (g?.ownerIp == null) {
                delay(500)
                g = currentInfo()
            }
            g
        }
        if (info == null) {
            stop()
            throw HotspotException("Hotspot did not start in time. Toggle Wi-Fi off/on and retry.")
        }
        onChanged(info)
        return info
    }

    suspend fun stop() {
        active = false
        removeGroup()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        channel?.let { runCatching { it.close() } }
        channel = null
    }

    fun refresh() {
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.requestGroupInfo(ch) { group ->
            if (!active) return@requestGroupInfo
            if (group == null) { onChanged(null); return@requestGroupInfo }
            mgr.requestConnectionInfo(ch) { conn ->
                if (active) onChanged(toInfo(group, conn))
            }
        }
    }

    private suspend fun currentInfo(): GroupInfo? {
        val mgr = manager ?: return null
        val ch = channel ?: return null
        val group: WifiP2pGroup = suspendCancellableCoroutine<WifiP2pGroup?> { cont ->
            mgr.requestGroupInfo(ch) { cont.resume(it) }
        } ?: return null
        val conn: WifiP2pInfo? = suspendCancellableCoroutine { cont ->
            mgr.requestConnectionInfo(ch) { cont.resume(it) }
        }
        return toInfo(group, conn)
    }

    private fun toInfo(group: WifiP2pGroup, conn: WifiP2pInfo?): GroupInfo {
        val ip = conn?.takeIf { it.groupFormed }?.groupOwnerAddress?.takeIf { it is Inet4Address }
            ?: interfaceIp(group.`interface`)
        return GroupInfo(
            ssid = group.networkName ?: "",
            passphrase = group.passphrase,
            ownerIp = ip,
            clients = group.clientList.map {
                ClientDevice(
                    name = it.deviceName?.takeIf { n -> n.isNotBlank() } ?: "Device",
                    address = it.deviceAddress ?: "",
                )
            },
        )
    }

    /** Fallback: read the IPv4 address of the p2p interface (usually 192.168.49.1). */
    private fun interfaceIp(name: String?): InetAddress? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val candidates = if (name != null) ifaces.filter { it.name == name }
        else ifaces.filter { it.name.startsWith("p2p") }
        candidates.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address }
    }.getOrNull()

    private suspend fun createGroup(ch: WifiP2pManager.Channel, config: WifiP2pConfig): Int? =
        suspendCancellableCoroutine { cont ->
            try {
                manager!!.createGroup(ch, config, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { if (cont.isActive) cont.resume(null) }
                    override fun onFailure(reason: Int) { if (cont.isActive) cont.resume(reason) }
                })
            } catch (e: SecurityException) {
                if (cont.isActive) cont.resume(WifiP2pManager.ERROR)
            }
        }

    private suspend fun removeGroup() {
        val mgr = manager ?: return
        val ch = channel ?: return
        withTimeoutOrNull(3000) {
            suspendCancellableCoroutine<Unit> { cont ->
                mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() { if (cont.isActive) cont.resume(Unit) }
                    override fun onFailure(reason: Int) { if (cont.isActive) cont.resume(Unit) }
                })
            }
        }
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
    }

    private fun reasonText(reason: Int): String = when (reason) {
        WifiP2pManager.P2P_UNSUPPORTED -> "Wi-Fi Direct is not supported on this device"
        WifiP2pManager.BUSY -> "Wi-Fi Direct is busy. Turn Wi-Fi off and on, then try again."
        else -> "Couldn't create the hotspot (error $reason). Make sure Wi-Fi is on" +
            " and the system hotspot is off."
    }
}
