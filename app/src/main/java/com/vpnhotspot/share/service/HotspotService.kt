package com.vpnhotspot.share.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Network
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vpnhotspot.share.AppConfig
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.data.IpStatus
import com.vpnhotspot.share.data.Phase
import com.vpnhotspot.share.data.SharingState
import com.vpnhotspot.share.hotspot.HotspotException
import com.vpnhotspot.share.hotspot.WifiDirectHotspot
import com.vpnhotspot.share.proxy.ProxyServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs the VPN hotspot: verifies the VPN, creates the Wi-Fi Direct hotspot, runs the
 * VPN-bound proxy, and acts as a kill switch when the VPN drops.
 */
class HotspotService : Service() {

    companion object {
        const val ACTION_START = "com.vpnhotspot.share.START"
        const val ACTION_STOP = "com.vpnhotspot.share.STOP"
        private const val CLIENT_TTL_MS = 3 * 60 * 1000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, HotspotService::class.java).setAction(ACTION_START)
            )
        }

        fun stop(context: Context) {
            context.startService(Intent(context, HotspotService::class.java).setAction(ACTION_STOP))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableListOf<Job>()
    private var hotspot: WifiDirectHotspot? = null
    private var proxy: ProxyServer? = null
    private var proxyNetwork: Network? = null
    private var hostIp: InetAddress? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var shuttingDown = false
    private val proxyClients = ConcurrentHashMap<String, Long>()

    private val state get() = AppGraph.sharing

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        jobs.removeAll { !it.isActive }
        when (intent?.action) {
            ACTION_STOP -> {
                if (jobs.isEmpty() && proxy == null && hotspot == null) {
                    stopSelf()
                } else {
                    scope.launch { shutdown(null) }
                }
            }
            else -> {
                if (!goForeground("Starting…")) return START_NOT_STICKY
                if (jobs.isEmpty() && !shuttingDown) jobs += scope.launch { runSharing() }
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(text: String): Boolean = try {
        ServiceCompat.startForeground(
            this, Notifications.ID_SHARING,
            Notifications.sharing(this, AppConfig.APP_NAME, text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        true
    } catch (e: Exception) {
        state.update { SharingState(message = "Android blocked the background service: ${e.message}") }
        stopSelf()
        false
    }

    private fun setStatus(phase: Phase, text: String) {
        state.update { it.copy(phase = phase, statusText = text) }
    }

    // ────────────────────────────── start ──────────────────────────────

    private suspend fun runSharing() {
        Notifications.clearAlert(this)
        proxyClients.clear()
        state.value = SharingState(phase = Phase.STARTING, statusText = "Checking VPN…")

        val vpn = AppGraph.vpnMonitor.vpnNetwork.value
            ?: return shutdown("Connect your VPN app first, then start sharing.")

        setStatus(Phase.STARTING, "Verifying VPN public IP…")
        val exitIp = when (val r = AppGraph.verifyNow(vpn)) {
            is IpStatus.Verified -> r.vpnIp
            is IpStatus.Leak -> return shutdown(
                "Your VPN is connected, but traffic still exits from your normal IP (${r.ip}). " +
                    "Sharing was blocked to prevent a leak."
            )
            is IpStatus.Failed -> return shutdown("Couldn't verify the VPN: ${r.reason}.")
            else -> return shutdown("Couldn't verify the VPN.")
        }

        setStatus(Phase.STARTING, "Starting Wi-Fi hotspot…")
        val settings = AppGraph.settings.settings.value
        val hs = WifiDirectHotspot(this) { info -> onGroupChanged(info) }
        hotspot = hs
        val info = try {
            hs.start(settings.ssid, settings.password, settings.band.p2pValue)
        } catch (e: HotspotException) {
            return shutdown(e.message)
        } catch (e: SecurityException) {
            return shutdown("Missing permission for Wi-Fi Direct. Open the app and allow it.")
        }
        hostIp = info.ownerIp
        acquireLocks()

        if (!startProxy(vpn, settings.proxyPort, exitIp)) return

        state.update {
            it.copy(
                phase = Phase.SHARING,
                statusText = "Sharing VPN",
                ssid = info.ssid.ifEmpty { settings.ssid },
                password = info.passphrase ?: settings.password,
                hostIp = info.ownerIp?.hostAddress,
                proxyPort = settings.proxyPort,
                wifiClients = info.clients,
            )
        }
        jobs += scope.launch { watchVpn() }
        jobs += scope.launch { reverifyLoop() }
        jobs += scope.launch { pruneClients() }
        jobs += scope.launch { keepNotificationFresh() }
    }

    private suspend fun startProxy(vpn: Network, port: Int, exitIp: String): Boolean {
        val ip = hostIp ?: run {
            scope.launch { shutdown("Hotspot has no IP address. Please retry.") }
            return false
        }
        // The hotspot interface may take a moment to get its address: retry briefly.
        var lastError: IOException? = null
        repeat(10) {
            try {
                val p = ProxyServer(ip, port, vpn, proxyListener)
                p.exitIp = exitIp
                p.start()
                proxy = p
                proxyNetwork = vpn
                return true
            } catch (e: IOException) {
                lastError = e
                delay(700)
            }
        }
        scope.launch {
            shutdown("Couldn't open port $port (${lastError?.message}). Change the port in Settings.")
        }
        return false
    }

    private val proxyListener = object : ProxyServer.Listener {
        override fun onClientSeen(ip: String) {
            val isNew = proxyClients.put(ip, System.currentTimeMillis()) == null
            if (isNew) state.update { it.copy(proxyClients = proxyClients.keys.toSet()) }
        }

        override fun onConnectionsChanged(active: Int) {
            state.update { it.copy(activeConnections = active.coerceAtLeast(0)) }
        }
    }

    // ───────────────────────── VPN kill switch ─────────────────────────

    private suspend fun watchVpn() {
        AppGraph.vpnMonitor.vpnNetwork.collectLatest { n ->
            val phase = state.value.phase
            if (phase == Phase.SHARING && n != proxyNetwork) {
                pauseSharing(
                    if (n == null) "VPN disconnected. Sharing paused – no traffic leaves without the VPN."
                    else "VPN reconnected. Re-verifying before sharing again…"
                )
                if (n == null) {
                    Notifications.alert(
                        this, "VPN protection lost",
                        "Sharing paused. Connected devices have no internet until the VPN is back."
                    )
                    if (!AppGraph.settings.settings.value.autoResume) {
                        shutdown("VPN disconnected – sharing stopped to protect connected devices.")
                        return@collectLatest
                    }
                }
            }
            if (n != null && state.value.phase == Phase.PAUSED_VPN_LOST) tryResume(n)
        }
    }

    private fun pauseSharing(reason: String) {
        proxy?.stop()
        proxy = null
        proxyNetwork = null
        state.update { it.copy(phase = Phase.PAUSED_VPN_LOST, statusText = reason, activeConnections = 0) }
        Notifications.update(this, "Sharing paused", reason)
    }

    private suspend fun tryResume(n: Network) {
        setStatus(Phase.PAUSED_VPN_LOST, "VPN is back. Verifying public IP…")
        when (val r = AppGraph.verifyNow(n)) {
            is IpStatus.Verified -> {
                if (AppGraph.vpnMonitor.vpnNetwork.value != n) return
                val port = state.value.proxyPort
                if (startProxy(n, port, r.vpnIp)) {
                    setStatus(Phase.SHARING, "Sharing VPN")
                    Notifications.clearAlert(this)
                }
            }
            is IpStatus.Leak -> setStatus(
                Phase.PAUSED_VPN_LOST,
                "VPN is not changing your public IP (${r.ip}). Still paused to protect you."
            )
            is IpStatus.Failed -> setStatus(Phase.PAUSED_VPN_LOST, "Paused: ${r.reason}. Retrying…")
            else -> Unit
        }
    }

    /** Re-checks the exit IP periodically; retries resuming while paused. */
    private suspend fun reverifyLoop() {
        var failures = 0
        while (scope.isActive) {
            val paused = state.value.phase == Phase.PAUSED_VPN_LOST
            delay(if (paused) 30_000L else AppConfig.REVERIFY_INTERVAL_MS)
            when (state.value.phase) {
                Phase.SHARING -> {
                    val n = proxyNetwork ?: continue
                    when (val r = AppGraph.verifyNow(n)) {
                        is IpStatus.Verified -> { failures = 0; proxy?.exitIp = r.vpnIp }
                        is IpStatus.Leak -> {
                            pauseSharing("Leak check failed: VPN exits with your normal IP. Sharing paused.")
                            Notifications.alert(this, "VPN protection lost", "Traffic was not going through the VPN. Sharing paused.")
                        }
                        else -> if (++failures >= 2) {
                            failures = 0
                            pauseSharing("VPN has no internet. Sharing paused.")
                        }
                    }
                }
                Phase.PAUSED_VPN_LOST -> AppGraph.vpnMonitor.vpnNetwork.value?.let { tryResume(it) }
                else -> Unit
            }
        }
    }

    private suspend fun pruneClients() {
        while (scope.isActive) {
            delay(30_000)
            val cutoff = System.currentTimeMillis() - CLIENT_TTL_MS
            val removed = proxyClients.entries.removeIf { it.value < cutoff }
            if (removed) state.update { it.copy(proxyClients = proxyClients.keys.toSet()) }
        }
    }

    private suspend fun keepNotificationFresh() {
        state.map { Triple(it.phase, it.connectedCount, it.ssid) }
            .distinctUntilChanged()
            .collectLatest { (phase, count, ssid) ->
                when (phase) {
                    Phase.SHARING -> Notifications.update(
                        this, "Sharing VPN on $ssid",
                        "$count device(s) connected • Proxy ${state.value.hostIp}:${state.value.proxyPort}"
                    )
                    Phase.PAUSED_VPN_LOST -> Notifications.update(
                        this, "Sharing paused – VPN lost", state.value.statusText
                    )
                    else -> Unit
                }
            }
    }

    private fun onGroupChanged(info: WifiDirectHotspot.GroupInfo?) {
        val phase = state.value.phase
        if (phase != Phase.SHARING && phase != Phase.PAUSED_VPN_LOST) return
        if (info == null) {
            scope.launch { shutdown("The hotspot was turned off (Wi-Fi disabled or taken by another app).") }
        } else {
            state.update { it.copy(wifiClients = info.clients) }
        }
    }

    // ────────────────────────────── stop ──────────────────────────────

    private suspend fun shutdown(message: String?) {
        if (shuttingDown) return
        shuttingDown = true
        state.update { it.copy(phase = Phase.STOPPING, statusText = "Stopping…") }
        proxy?.stop()
        proxy = null
        proxyNetwork = null
        withContext(NonCancellable) { hotspot?.stop() }
        hotspot = null
        releaseLocks()
        val current = jobs.toList()
        jobs.clear()
        state.value = SharingState(message = message)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        shuttingDown = false
        AppGraph.checkIp()
        current.forEach { it.cancel() } // may cancel the caller itself: keep this last
    }

    override fun onDestroy() {
        proxy?.stop()
        proxy = null
        val hs = hotspot
        hotspot = null
        if (hs != null) AppGraph.appScope.launch(Dispatchers.Main) { hs.stop() }
        releaseLocks()
        if (state.value.phase != Phase.IDLE) state.value = SharingState()
        scope.cancel()
        super.onDestroy()
    }

    // ───────────────────── power (held only while sharing) ─────────────────────

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VPNHotspot:sharing")
                .apply { setReferenceCounted(false); acquire() }
        }
        if (wifiLock == null) {
            wifiLock = getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "VPNHotspot:sharing")
                .apply { setReferenceCounted(false); acquire() }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }
}
