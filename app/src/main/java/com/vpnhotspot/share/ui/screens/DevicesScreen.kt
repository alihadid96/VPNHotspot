package com.vpnhotspot.share.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.BackTopBar
import com.vpnhotspot.share.ui.components.SectionLabel
import com.vpnhotspot.share.ui.theme.Palette

@Composable
fun DevicesScreen(onBack: () -> Unit) {
    val sharing by AppGraph.sharing.collectAsStateWithLifecycle()

    Scaffold(containerColor = Palette.Background, topBar = { BackTopBar("Connected devices", onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            if (!sharing.hotspotOn) {
                Text("The hotspot is off.", color = Palette.TextSecondary, modifier = Modifier.padding(top = 8.dp))
            }

            SectionLabel("Sharing the VPN (${sharing.proxyClients.size})")
            AppCard(Modifier.fillMaxWidth()) {
                if (sharing.proxyClients.isEmpty()) {
                    Text(
                        "No device is using the proxy yet. Devices appear here once they set the proxy and browse.",
                        color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    sharing.proxyClients.sorted().forEachIndexed { i, ip ->
                        if (i > 0) HorizontalDivider(color = Palette.CardBorder)
                        DeviceRow(Icons.Filled.Shield, ip, "Traffic goes through the VPN", Palette.Green)
                    }
                }
            }

            SectionLabel("Joined the Wi-Fi (${sharing.wifiClients.size})")
            AppCard(Modifier.fillMaxWidth()) {
                if (sharing.wifiClients.isEmpty()) {
                    Text(
                        "No devices reported by Android. Some phones don't report laptops here – the list above is the reliable one.",
                        color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    sharing.wifiClients.forEachIndexed { i, d ->
                        if (i > 0) HorizontalDivider(color = Palette.CardBorder)
                        DeviceRow(Icons.Filled.Smartphone, d.name, d.address, Palette.BlueLight)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "A device that joins the Wi-Fi but doesn't set the proxy gets no internet. It cannot bypass the VPN.",
                color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun DeviceRow(icon: ImageVector, title: String, subtitle: String, tint: androidx.compose.ui.graphics.Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Palette.TextPrimary)
            Text(subtitle, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
