package com.vpnhotspot.share.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.data.ClientState
import com.vpnhotspot.share.data.IpStatus
import com.vpnhotspot.share.data.Phase
import com.vpnhotspot.share.data.SharingState
import com.vpnhotspot.share.service.HotspotService
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.KeyValue
import com.vpnhotspot.share.ui.components.StatusDot
import com.vpnhotspot.share.ui.theme.Palette
import com.vpnhotspot.share.util.Permissions

private data class DialogSpec(
    val title: String,
    val text: String,
    val confirm: String,
    val onConfirm: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHelp: () -> Unit,
) {
    val context = LocalContext.current
    val sharing by AppGraph.sharing.collectAsStateWithLifecycle()
    val ip by AppGraph.ipStatus.collectAsStateWithLifecycle()
    val vpnNetwork by AppGraph.vpnMonitor.vpnNetwork.collectAsStateWithLifecycle()
    val vpnConnected = vpnNetwork != null
    var dialog by remember { mutableStateOf<DialogSpec?>(null) }
    val client by AppGraph.client.collectAsStateWithLifecycle()
    // Share mode by default; open in Join mode if this phone is currently a client.
    var shareMode by rememberSaveable { mutableStateOf(AppGraph.client.value is ClientState.Idle) }

    fun proceedStart() {
        when {
            !Permissions.isWifiOn(context) -> dialog = DialogSpec(
                "Turn on Wi-Fi",
                "Wi-Fi must be ON to create the hotspot. You don't need to be connected to a Wi-Fi network.",
                "Open Wi-Fi",
            ) { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) }
            Permissions.needsLocationOn(context) -> dialog = DialogSpec(
                "Turn on Location",
                "On Android 10–12, Wi-Fi Direct only works while Location is on. VPN Hotspot never reads your location.",
                "Open settings",
            ) { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            else -> HotspotService.start(context)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (Permissions.criticalMissing(context).isEmpty()) {
            proceedStart()
        } else {
            dialog = DialogSpec(
                "Permission needed",
                "Android requires the \"Nearby devices\" (or Location on older Android) permission to " +
                    "create a Wi-Fi Direct hotspot. VPN Hotspot doesn't use it to find your location.",
                "App settings",
            ) { openAppSettings(context) }
        }
    }

    fun onMainButton() {
        when (sharing.phase) {
            Phase.SHARING, Phase.PAUSED_VPN_LOST, Phase.STARTING -> HotspotService.stop(context)
            Phase.STOPPING -> Unit
            Phase.IDLE -> {
                if (!vpnConnected) {
                    dialog = DialogSpec(
                        "Connect your VPN first",
                        "Open your VPN app and connect. Then come back and press START.\n\n" +
                            "If your VPN is connected but not detected, check that its split-tunnelling " +
                            "settings don't exclude VPN Hotspot.",
                        "VPN settings",
                    ) { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    return
                }
                val missing = Permissions.missing(context)
                if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray()) else proceedStart()
            }
        }
    }

    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, null, tint = Palette.Green, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("VPN Hotspot", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = onOpenHelp) {
                        Icon(Icons.AutoMirrored.Filled.HelpOutline, "How to connect")
                    }
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, "Settings") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.Background),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val clientActive = client !is ClientState.Idle
            ModeSwitch(
                shareMode = shareMode,
                locked = sharing.phase != Phase.IDLE || clientActive,
                onChange = { shareMode = it },
            )
            Spacer(Modifier.height(14.dp))
            if (!shareMode) {
                ClientPanel()
            } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                StatusTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.Shield,
                    label = "VPN",
                    value = if (vpnConnected) "Connected" else "Disconnected",
                    color = if (vpnConnected) Palette.Green else Palette.Red,
                )
                val (hsText, hsColor) = when (sharing.phase) {
                    Phase.SHARING -> "ON" to Palette.Blue
                    Phase.PAUSED_VPN_LOST -> "PAUSED" to Palette.Amber
                    Phase.STARTING -> "STARTING" to Palette.BlueLight
                    Phase.STOPPING -> "STOPPING" to Palette.Muted
                    Phase.IDLE -> "OFF" to Palette.Muted
                }
                StatusTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.Wifi,
                    label = "Hotspot",
                    value = hsText,
                    color = hsColor,
                )
            }

            Spacer(Modifier.height(16.dp))
            ConnectionIndicator(vpnConnected = vpnConnected, ip = ip, sharing = sharing)
            Spacer(Modifier.height(20.dp))

            MainButton(phase = sharing.phase, vpnConnected = vpnConnected, onClick = { onMainButton() })

            Spacer(Modifier.height(14.dp))
            Text(
                text = statusLine(sharing, vpnConnected),
                color = if (sharing.phase == Phase.PAUSED_VPN_LOST) Palette.Amber else Palette.TextSecondary,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )

            AnimatedVisibility(
                visible = sharing.message != null && sharing.phase == Phase.IDLE,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                AppCard(Modifier.fillMaxWidth().padding(top = 14.dp), borderColor = Palette.Red.copy(alpha = 0.6f)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Warning, null, tint = Palette.Red)
                        Spacer(Modifier.width(10.dp))
                        Text(sharing.message.orEmpty(), color = Palette.TextPrimary)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                AppCard(Modifier.weight(1f), onClick = onOpenDevices) {
                    Icon(Icons.Filled.Devices, null, tint = Palette.BlueLight)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${sharing.connectedCount}",
                        fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                    )
                    Text("Connected devices", color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
                PublicIpCard(Modifier.weight(1f), ip = ip, vpnConnected = vpnConnected)
            }

            AnimatedVisibility(
                visible = sharing.hotspotOn,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                ConnectCard(sharing = sharing, onOpenQr = onOpenQr, onOpenHelp = onOpenHelp)
            }
            } // end share mode
            Spacer(Modifier.height(28.dp))
        }
    }

    dialog?.let { d ->
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(d.title) },
            text = { Text(d.text) },
            confirmButton = {
                TextButton(onClick = { dialog = null; runCatching { d.onConfirm() } }) { Text(d.confirm) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            containerColor = Palette.Navy,
        )
    }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    )
}

private fun statusLine(s: SharingState, vpnConnected: Boolean): String = when (s.phase) {
    Phase.IDLE -> if (vpnConnected) "Ready. Press START to share your VPN."
    else "Connect your VPN app first."
    Phase.SHARING -> "Sharing your VPN. ${s.activeConnections} active connection(s)."
    else -> s.statusText
}

@Composable
private fun StatusTile(modifier: Modifier, icon: ImageVector, label: String, value: String, color: Color) {
    AppCard(modifier, borderColor = color.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            StatusDot(color)
        }
        Spacer(Modifier.height(10.dp))
        val c by animateColorAsState(color, tween(400), label = "tile")
        Text(value, color = c, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

/** Devices → Phone → VPN → Internet, each link colored by real state. */
@Composable
private fun ConnectionIndicator(vpnConnected: Boolean, ip: IpStatus, sharing: SharingState) {
    val verified = ip is IpStatus.Verified
    val vpnColor = when {
        ip is IpStatus.Leak -> Palette.Red
        vpnConnected && verified -> Palette.Green
        vpnConnected -> Palette.Amber
        else -> Palette.Red
    }
    val devicesColor = when (sharing.phase) {
        Phase.SHARING -> Palette.Blue
        Phase.PAUSED_VPN_LOST -> Palette.Amber
        else -> Palette.Muted
    }
    val nodes = listOf(
        "Devices" to devicesColor,
        "Phone" to if (sharing.hotspotOn) Palette.Blue else Palette.Muted,
        "VPN" to vpnColor,
        "Internet" to if (vpnConnected && verified) Palette.Green else Palette.Muted,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(Palette.Navy)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        nodes.forEachIndexed { i, (name, color) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StatusDot(color, 12)
                Spacer(Modifier.height(4.dp))
                Text(name, fontSize = 11.sp, color = Palette.TextSecondary)
            }
            if (i < nodes.lastIndex) {
                val next = nodes[i + 1].second
                val lineColor by animateColorAsState(
                    if (color == Palette.Muted || next == Palette.Muted) Palette.CardBorder else next,
                    tween(500), label = "link",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                        .padding(bottom = 16.dp)
                        .height(2.dp)
                        .background(lineColor)
                )
            }
        }
    }
}

@Composable
private fun MainButton(phase: Phase, vpnConnected: Boolean, onClick: () -> Unit) {
    val active = phase == Phase.SHARING
    val paused = phase == Phase.PAUSED_VPN_LOST
    val busy = phase == Phase.STARTING || phase == Phase.STOPPING
    val base = when {
        paused -> Palette.Amber
        active || busy -> Palette.Blue
        vpnConnected -> Palette.Blue
        else -> Palette.Muted
    }
    val color by animateColorAsState(base, tween(500), label = "btn")
    val transition = rememberInfiniteTransition(label = "pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "pulse",
    )
    val pressScale by animateFloatAsState(if (busy) 0.96f else 1f, tween(300, easing = FastOutSlowInEasing), label = "s")

    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
        if (active || paused) {
            Canvas(Modifier.fillMaxSize()) {
                for (k in 0..1) {
                    val p = (pulse + k * 0.5f) % 1f
                    drawCircle(
                        color = color.copy(alpha = (1f - p) * 0.45f),
                        radius = size.minDimension / 2f * (0.72f + 0.28f * p),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                }
            }
        }
        Box(
            Modifier
                .size(184.dp)
                .scale(pressScale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = 0.95f), color.copy(alpha = 0.55f), Palette.Navy)
                    )
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = androidx.compose.material3.ripple(color = Color.White),
                    enabled = phase != Phase.STOPPING,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (phase == Phase.STARTING) "TAP TO CANCEL" else "STOPPING",
                        color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    )
                }
            } else {
                Text(
                    text = if (active || paused) "STOP\nSHARING" else "START\nVPN HOTSPOT",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PublicIpCard(modifier: Modifier, ip: IpStatus, vpnConnected: Boolean) {
    val (title, sub, color) = when (ip) {
        is IpStatus.Verified -> Triple(ip.vpnIp, "VPN IP verified", Palette.Green)
        is IpStatus.Checking -> Triple("Checking…", "Public IP", Palette.Amber)
        is IpStatus.Leak -> Triple(ip.ip, "NOT protected", Palette.Red)
        is IpStatus.Failed -> Triple("Unverified", ip.reason, Palette.Red)
        IpStatus.Unknown -> Triple("—", if (vpnConnected) "Not verified" else "No VPN", Palette.Muted)
    }
    AppCard(modifier, borderColor = color.copy(alpha = 0.45f), onClick = { AppGraph.checkIp() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Language, null, tint = color)
            Spacer(Modifier.weight(1f))
            if (ip is IpStatus.Checking) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Palette.Amber)
            } else {
                Icon(Icons.Filled.Refresh, "Re-check IP", tint = Palette.Muted, modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title, color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
            fontSize = if (title.length > 13) 16.sp else 20.sp, maxLines = 1,
        )
        Text(sub, color = color, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
    }
}

@Composable
private fun ConnectCard(sharing: SharingState, onOpenQr: () -> Unit, onOpenHelp: () -> Unit) {
    var showPw by rememberSaveable { mutableStateOf(false) }
    AppCard(Modifier.fillMaxWidth().padding(top = 14.dp), borderColor = Palette.Blue.copy(alpha = 0.5f)) {
        Text("Connect other devices", style = MaterialTheme.typography.titleMedium, color = Palette.TextPrimary)
        Spacer(Modifier.height(6.dp))
        KeyValue("Wi-Fi name", sharing.ssid.orEmpty())
        KeyValue("Password", if (showPw) sharing.password.orEmpty() else "••••••••") {
            IconButton(onClick = { showPw = !showPw }, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    if (showPw) "Hide password" else "Show password",
                    tint = Palette.TextSecondary, modifier = Modifier.size(18.dp),
                )
            }
        }
        KeyValue("Proxy (HTTP/SOCKS5)", "${sharing.hostIp}:${sharing.proxyPort}")
        Text(
            "Auto-config URL: http://${sharing.hostIp}:${sharing.proxyPort}/proxy.pac",
            color = Palette.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onOpenQr,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Blue),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.QrCode2, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("QR code")
            }
            Button(
                onClick = onOpenHelp,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.CardBorder),
                modifier = Modifier.weight(1f),
            ) { Text("How to connect") }
        }
    }
}

/** Two-way switch: share this phone's VPN, or join another phone's VPN hotspot. */
@Composable
private fun ModeSwitch(shareMode: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(Palette.Navy)
            .padding(4.dp),
    ) {
        listOf(true to "Share my VPN", false to "Join a hotspot").forEach { (value, label) ->
            val selected = shareMode == value
            val bg by animateColorAsState(if (selected) Palette.Blue else Color.Transparent, tween(300), label = "mode")
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(bg)
                    .clickable(enabled = !locked && !selected) { onChange(value) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) Color.White else if (locked) Palette.Muted else Palette.TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
