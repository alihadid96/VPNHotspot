package com.vpnhotspot.share.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.client.ClientPrefs
import com.vpnhotspot.share.client.ClientVpnService
import com.vpnhotspot.share.client.HotspotFinder
import com.vpnhotspot.share.data.ClientState
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.KeyValue
import com.vpnhotspot.share.ui.components.StatusDot
import com.vpnhotspot.share.ui.theme.Palette
import kotlinx.coroutines.delay

/** "Join hotspot" mode: one tap routes this whole device through a sharing phone's VPN. */
@Composable
fun ClientPanel() {
    val context = LocalContext.current
    val client by AppGraph.client.collectAsStateWithLifecycle()
    var hotspotFound by remember { mutableStateOf(HotspotFinder.find(context) != null) }
    var portText by rememberSaveable { mutableStateOf(ClientPrefs.port(context).toString()) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    var consentDenied by remember { mutableStateOf(false) }

    // Re-check for the hotspot Wi-Fi while idle (user may be joining it right now).
    LaunchedEffect(client is ClientState.Idle) {
        while (true) {
            hotspotFound = HotspotFinder.find(context) != null
            delay(2000)
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            consentDenied = false
            ClientVpnService.connect(context)
        } else {
            consentDenied = true
        }
    }

    fun onButton() {
        when (client) {
            is ClientState.Connected, is ClientState.Connecting -> ClientVpnService.disconnect(context)
            is ClientState.Idle -> {
                portText.toIntOrNull()?.takeIf { it in 1024..65535 }?.let { ClientPrefs.setPort(context, it) }
                val intent = VpnService.prepare(context)
                if (intent != null) consent.launch(intent) else ClientVpnService.connect(context)
            }
        }
    }

    val connected = client is ClientState.Connected
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MiniTile(
                Modifier.weight(1f), Icons.Filled.Wifi, "Hotspot Wi-Fi",
                if (hotspotFound) "Found" else "Not joined",
                if (hotspotFound) Palette.Blue else Palette.Red,
            )
            MiniTile(
                Modifier.weight(1f), Icons.Filled.Lock, "Tunnel",
                when (client) {
                    is ClientState.Connected -> "Connected"
                    is ClientState.Connecting -> "Connecting"
                    is ClientState.Idle -> "Off"
                },
                when (client) {
                    is ClientState.Connected -> Palette.Green
                    is ClientState.Connecting -> Palette.Amber
                    is ClientState.Idle -> Palette.Muted
                },
            )
        }

        Spacer(Modifier.height(20.dp))
        BigRoundButton(
            label = if (client is ClientState.Idle) "CONNECT" else "DISCONNECT",
            color = when {
                connected -> Palette.Green
                client is ClientState.Connecting -> Palette.Amber
                hotspotFound -> Palette.Blue
                else -> Palette.Muted
            },
            pulsing = connected,
            busy = client is ClientState.Connecting,
            onClick = { onButton() },
        )
        Spacer(Modifier.height(14.dp))
        val line = when (val c = client) {
            is ClientState.Connecting -> c.step
            is ClientState.Connected -> "All apps on this device now use the sharing phone's VPN."
            is ClientState.Idle -> if (hotspotFound) "Hotspot found. Tap CONNECT." else
                "Join the sharing phone's \"DIRECT-…\" Wi-Fi, then tap CONNECT."
        }
        Text(line, color = Palette.TextSecondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)

        val message = (client as? ClientState.Idle)?.message
            ?: if (consentDenied) "VPN permission is needed so this device's traffic can go to the sharing phone." else null
        AnimatedVisibility(message != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            AppCard(Modifier.fillMaxWidth().padding(top = 14.dp), borderColor = Palette.Red.copy(alpha = 0.6f)) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.Warning, null, tint = Palette.Red)
                    Spacer(Modifier.width(10.dp))
                    Text(message.orEmpty(), color = Palette.TextPrimary)
                }
            }
        }

        val c = client
        AnimatedVisibility(c is ClientState.Connected, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            if (c is ClientState.Connected) {
                AppCard(Modifier.fillMaxWidth().padding(top = 14.dp), borderColor = Palette.Green.copy(alpha = 0.5f)) {
                    KeyValue("Your public IP", c.exitIp ?: "checking…")
                    KeyValue("Sharing phone", "${c.host}:${c.port}")
                    KeyValue("Sent / received", "${formatBytes(c.txBytes)} / ${formatBytes(c.rxBytes)}")
                    Text(
                        "The public IP should match the VPN IP shown on the sharing phone.",
                        color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        if (client is ClientState.Idle) {
            AppCard(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                Text("How it works", style = MaterialTheme.typography.titleMedium, color = Palette.TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "1. On the sharing phone, press START VPN HOTSPOT.\n" +
                        "2. On this phone, join its \"DIRECT-…\" Wi-Fi (scan its QR code).\n" +
                        "3. Tap CONNECT here. No proxy settings needed.",
                    color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { runCatching { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) } },
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.CardBorder),
                    ) { Text("Open Wi-Fi") }
                    TextButton(onClick = { showAdvanced = !showAdvanced }) {
                        Text(if (showAdvanced) "Hide advanced" else "Advanced")
                    }
                }
                AnimatedVisibility(showAdvanced) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { v -> portText = v.filter { it.isDigit() }.take(5) },
                        label = { Text("Sharing phone's proxy port") },
                        supportingText = { Text("Only change this if it was changed on the sharing phone") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Palette.Blue, unfocusedBorderColor = Palette.CardBorder,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

private fun formatBytes(b: Long): String = when {
    b >= 1L shl 30 -> String.format("%.2f GB", b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> String.format("%.1f MB", b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> String.format("%.0f KB", b / (1L shl 10).toDouble())
    else -> "$b B"
}

@Composable
private fun MiniTile(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    color: Color,
) {
    AppCard(modifier, borderColor = color.copy(alpha = 0.45f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.weight(1f))
            StatusDot(color)
        }
        Spacer(Modifier.height(10.dp))
        Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

@Composable
fun BigRoundButton(label: String, color: Color, pulsing: Boolean, busy: Boolean, onClick: () -> Unit) {
    val c by animateColorAsState(color, tween(500), label = "btn")
    val transition = rememberInfiniteTransition(label = "pulse")
    val pulse by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "p",
    )
    Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
        if (pulsing) {
            Canvas(Modifier.fillMaxSize()) {
                for (k in 0..1) {
                    val p = (pulse + k * 0.5f) % 1f
                    drawCircle(
                        color = c.copy(alpha = (1f - p) * 0.45f),
                        radius = size.minDimension / 2f * (0.72f + 0.28f * p),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                }
            }
        }
        Box(
            Modifier
                .size(184.dp)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(c.copy(alpha = 0.95f), c.copy(alpha = 0.55f), Palette.Navy)))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("TAP TO CANCEL", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
            }
        }
    }
}
