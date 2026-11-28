package com.vpnhotspot.share.client

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vpnhotspot.share.AppConfig
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.R
import com.vpnhotspot.share.data.ClientState
import com.vpnhotspot.share.service.Notifications
import com.vpnhotspot.share.vpn.PublicIpChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/** Finds the Wi-Fi network of a VPN Hotspot (Wi-Fi Direct groups use 192.168.49.0/24). */
object HotspotFinder {
    data class Found(val network: Network, val host: String)

    @Suppress("DEPRECATION")
    fun find(context: Context): Found? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            val inSubnet = lp.linkAddresses.any { la ->
                val a = la.address
                a is Inet4Address && a.address[0] == 192.toByte() && a.address[1] == 168.toByte() &&
                    a.address[2] == 49.toByte()
            }
            if (!inSubnet) continue
            val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                ?.gateway?.hostAddress
            return Found(n, gw?.takeIf { it.startsWith("192.168.49.") } ?: "192.168.49.1")
        }
        return null
    }
}

/** Port the client connects to (only differs if the sharing phone changed it). */
object ClientPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("client", Context.MODE_PRIVATE)
    fun port(c: Context): Int = prefs(c).getInt("port", AppConfig.DEFAULT_PROXY_PORT)
    fun setPort(c: Context, port: Int) = prefs(c).edit().putInt("port", port).apply()
}

/**
 * Client mode: routes ALL traffic of this device (TCP + UDP + DNS) to the sharing phone's
 * proxy through a local VPN interface, using hev-socks5-tunnel. Nothing to configure.
 *
 * This app itself is excluded from the tunnel and bound to the hotspot Wi-Fi, so the tunnel
 * engine's connections to the sharing phone never loop back into the tunnel. If the hotspot
 * goes away the tunnel stays a dead end, so traffic is not leaked over mobile data.
 */
class ClientVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.vpnhotspot.share.CLIENT_CONNECT"
        const val ACTION_DISCONNECT = "com.vpnhotspot.share.CLIENT_DISCONNECT"
        private const val NOTIF_ID = 3
        private const val TUN_V4 = "198.18.0.1"
        private const val TUN_V6 = "fd6e:7670:6e::1"
        private const val MAPPED_DNS = "198.18.0.2"
        private const val MTU = 8500

        fun connect(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, ClientVpnService::class.java).setAction(ACTION_CONNECT)
            )
        }

        fun disconnect(context: Context) {
            context.startService(Intent(context, ClientVpnService::class.java).setAction(ACTION_DISCONNECT))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var connectJob: Job? = null
    private var tun: ParcelFileDescriptor? = null
    private var hotspotNetwork: Network? = null
    private var keepAlive: ConnectivityManager.NetworkCallback? = null
    private var stopping = false
    private val cm by lazy { getSystemService(ConnectivityManager::class.java) }
    private val state get() = AppGraph.client

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> scope.launch { teardown(null) }
            else -> {
                if (!goForeground()) return START_NOT_STICKY
                if (connectJob?.isActive != true && tun == null) {
                    connectJob = scope.launch { connectFlow() }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean = try {
        val n = NotificationCompat.Builder(this, Notifications.CHANNEL_SHARING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Connected through VPN Hotspot")
            .setContentText("All traffic goes through the sharing phone's VPN")
            .setOngoing(true)
            .setContentIntent(
                android.app.PendingIntent.getActivity(
                    this, 0,
                    Intent(this, com.vpnhotspot.share.ui.MainActivity::class.java),
                    android.app.PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
        true
    } catch (e: Exception) {
        state.value = ClientState.Idle("Android blocked the service: ${e.message}")
        stopSelf()
        false
    }

    private suspend fun connectFlow() {
        state.value = ClientState.Connecting("Looking for the hotspot Wi-Fi…")
        val found = HotspotFinder.find(this)
            ?: return teardown("Join the \"DIRECT-…\" Wi-Fi of the sharing phone first, then tap Connect.")
        val port = ClientPrefs.port(this)
        hotspotNetwork = found.network
        holdNetwork()
        // Every socket of THIS app (incl. the native tunnel engine) goes over the hotspot Wi-Fi.
        cm.bindProcessToNetwork(found.network)

        state.value = ClientState.Connecting("Checking the sharing phone…")
        val reachable = withContext(Dispatchers.IO) {
            runCatching {
                found.network.socketFactory.createSocket().use { s ->
                    s.connect(InetSocketAddress(found.host, port), 4000)
                }
            }.isSuccess
        }
        if (!reachable) {
            return teardown(
                "Can't reach the sharing phone at ${found.host}:$port. Make sure sharing is ON there."
            )
        }

        state.value = ClientState.Connecting("Starting secure tunnel…")
        val builder = Builder()
            .setSession("VPN Hotspot")
            .setMtu(MTU)
            .addAddress(TUN_V4, 32)
            .addRoute("0.0.0.0", 0)
            .addAddress(TUN_V6, 128)
            .addRoute("::", 0) // capture IPv6 too, so it can't bypass the tunnel
            .addDnsServer(MAPPED_DNS)
            .setBlocking(false)
            .setUnderlyingNetworks(arrayOf(found.network))
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        runCatching { builder.addDisallowedApplication(packageName) }
        val fd = try {
            builder.establish()
        } catch (e: Exception) {
            null
        } ?: return teardown("VPN permission was not granted.")
        tun = fd

        val conf = File(cacheDir, "tunnel.yml")
        conf.writeText(
            """
            misc:
              task-stack-size: 24576
            tunnel:
              mtu: $MTU
              icmp: 'reply'
            socks5:
              port: $port
              address: '${found.host}'
              udp: 'udp'
            mapdns:
              address: $MAPPED_DNS
              port: 53
              network: 240.0.0.0
              netmask: 240.0.0.0
              cache-size: 10000
            """.trimIndent() + "\n"
        )
        val started = withContext(Dispatchers.IO) {
            TProxyService.TProxyStartService(conf.absolutePath, fd.fd)
        }
        if (!started) return teardown("The tunnel engine failed to start.")

        state.value = ClientState.Connected(found.host, port)
        scope.launch { fetchExitIp(found, port) }
        scope.launch { pollStats() }
    }

    /** Shows the public IP this device now uses (should be the sharing phone's VPN IP). */
    private suspend fun fetchExitIp(found: HotspotFinder.Found, port: Int) {
        val ip = withContext(Dispatchers.IO) {
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(found.host, port))
            runCatching {
                val c = found.network.openConnection(URL("http://api.ipify.org"), proxy) as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.inputStream.bufferedReader().use { it.readText().trim() }.also { c.disconnect() }
            }.getOrNull()?.takeIf { PublicIpChecker.isIpv4(it) }
        }
        val s = state.value
        if (s is ClientState.Connected) state.value = s.copy(exitIp = ip ?: "unavailable")
    }

    private suspend fun pollStats() {
        while (scope.isActive && tun != null) {
            delay(2000)
            val st = runCatching { TProxyService.TProxyGetStats() }.getOrNull() ?: continue
            val s = state.value
            if (s is ClientState.Connected && st.size >= 4) {
                state.value = s.copy(txBytes = st[1], rxBytes = st[3])
            }
        }
    }

    /** Keeps Android from dropping the "no internet" hotspot Wi-Fi, and notices if it's lost. */
    private fun holdNetwork() {
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (network == hotspotNetwork) {
                    scope.launch { teardown("Disconnected from the hotspot Wi-Fi.") }
                }
            }
        }
        runCatching { cm.requestNetwork(req, cb) }.onSuccess { keepAlive = cb }
    }

    private suspend fun teardown(message: String?) {
        if (stopping) return
        stopping = true
        withContext(Dispatchers.IO) {
            if (tun != null) runCatching { TProxyService.TProxyStopService() }
        }
        runCatching { tun?.close() }
        tun = null
        runCatching { cm.bindProcessToNetwork(null) }
        keepAlive?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        keepAlive = null
        hotspotNetwork = null
        state.value = ClientState.Idle(message)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        stopping = false
        connectJob?.cancel()
    }

    override fun onRevoke() {
        scope.launch { teardown("Another VPN app took over.") }
    }

    override fun onDestroy() {
        if (tun != null) {
            runCatching { TProxyService.TProxyStopService() }
            runCatching { tun?.close() }
            tun = null
            runCatching { cm.bindProcessToNetwork(null) }
            keepAlive?.let { runCatching { cm.unregisterNetworkCallback(it) } }
            if (state.value !is ClientState.Idle) state.value = ClientState.Idle()
        }
        scope.cancel()
        super.onDestroy()
    }
}
