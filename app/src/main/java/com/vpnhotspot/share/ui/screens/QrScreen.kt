package com.vpnhotspot.share.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.BackTopBar
import com.vpnhotspot.share.ui.components.KeyValue
import com.vpnhotspot.share.ui.components.SectionLabel
import com.vpnhotspot.share.ui.theme.Palette
import com.vpnhotspot.share.util.QrCode

@Composable
fun QrScreen(onBack: () -> Unit) {
    val settings by AppGraph.settings.settings.collectAsStateWithLifecycle()
    val sharing by AppGraph.sharing.collectAsStateWithLifecycle()
    val ssid = sharing.ssid ?: settings.ssid
    val password = sharing.password ?: settings.password
    val host = sharing.hostIp ?: "192.168.49.1"
    val port = if (sharing.proxyPort > 0) sharing.proxyPort else settings.proxyPort
    val pacUrl = "http://$host:$port/proxy.pac"
    var showPw by rememberSaveable { mutableStateOf(false) }

    val wifiQr = remember(ssid, password) { QrCode.bitmap(QrCode.wifiPayload(ssid, password)).asImageBitmap() }
    val pacQr = remember(pacUrl) { QrCode.bitmap(pacUrl, 400).asImageBitmap() }

    Scaffold(containerColor = Palette.Background, topBar = { BackTopBar("Connect a device", onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!sharing.hotspotOn) {
                Text(
                    "The hotspot is off. Start it first so other devices can see it.",
                    color = Palette.Amber, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            Text("1 · Scan to join Wi-Fi", style = MaterialTheme.typography.titleMedium, color = Palette.TextPrimary)
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .size(260.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .padding(14.dp),
            ) {
                Image(wifiQr, "Wi-Fi QR code", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
            }
            Spacer(Modifier.height(14.dp))
            AppCard(Modifier.fillMaxWidth()) {
                KeyValue("Wi-Fi name", ssid)
                KeyValue("Password", if (showPw) password else "••••••••") {
                    IconButton(onClick = { showPw = !showPw }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            if (showPw) "Hide password" else "Show password",
                            tint = Palette.TextSecondary, modifier = Modifier.size(18.dp),
                        )
                    }
                }
                KeyValue("Security", "WPA2")
            }

            SectionLabel("2 · Set the proxy on that device")
            AppCard(Modifier.fillMaxWidth()) {
                KeyValue("Proxy host", host)
                KeyValue("Port", port.toString())
                KeyValue("Type", "HTTP or SOCKS5")
                Spacer(Modifier.height(8.dp))
                Text("Or use automatic proxy (PAC) URL:", color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                Text(pacUrl, color = Palette.BlueLight, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(150.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(8.dp),
                ) {
                    Image(pacQr, "Proxy auto-config URL QR code", Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Then open http://$host:$port in a browser on that device to confirm it shows the VPN IP.",
                    color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
