package com.vpnhotspot.share

import android.app.Application
import android.content.Context
import android.net.Network
import com.vpnhotspot.share.data.ClientState
import com.vpnhotspot.share.data.IpStatus
import com.vpnhotspot.share.data.Phase
import com.vpnhotspot.share.data.SettingsStore
import com.vpnhotspot.share.data.SharingState
import com.vpnhotspot.share.service.Notifications
import com.vpnhotspot.share.vpn.PublicIpChecker
import com.vpnhotspot.share.vpn.VpnMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VpnHotspotApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        Notifications.createChannels(this)
    }
}

/** Simple app-wide singletons (no DI framework needed for an app this size). */
object AppGraph {
    lateinit var settings: SettingsStore
        private set
    lateinit var vpnMonitor: VpnMonitor
        private set

    val sharing = MutableStateFlow(SharingState())
    val ipStatus = MutableStateFlow<IpStatus>(IpStatus.Unknown)
    val client = MutableStateFlow<ClientState>(ClientState.Idle())
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var checkJob: Job? = null

    fun init(context: Context) {
        settings = SettingsStore(context)
        vpnMonitor = VpnMonitor(context).also { it.start() }
        // Whenever the VPN appears/changes while idle, verify it. When it disappears, the
        // status goes back to Unknown: protection is never shown without a fresh check.
        appScope.launch {
            vpnMonitor.vpnNetwork.collect { n ->
                if (n == null) {
                    checkJob?.cancel()
                    ipStatus.value = IpStatus.Unknown
                } else if (sharing.value.phase == Phase.IDLE) {
                    checkIp()
                }
            }
        }
    }

    /** Fire-and-forget public IP check for the dashboard. */
    fun checkIp() {
        checkJob?.cancel()
        val n = vpnMonitor.vpnNetwork.value
        if (n == null) {
            ipStatus.value = IpStatus.Unknown
            return
        }
        ipStatus.value = IpStatus.Checking
        checkJob = appScope.launch(Dispatchers.IO) {
            val r = PublicIpChecker.verify(n, vpnMonitor)
            if (isActive && vpnMonitor.vpnNetwork.value == n) ipStatus.value = r
        }
    }

    /** Verification used by the service before (re)starting the proxy. */
    suspend fun verifyNow(n: Network): IpStatus {
        checkJob?.cancel()
        ipStatus.value = IpStatus.Checking
        val r = withContext(Dispatchers.IO) { PublicIpChecker.verify(n, vpnMonitor) }
        ipStatus.value = if (vpnMonitor.vpnNetwork.value == n) r else IpStatus.Unknown
        return r
    }
}
