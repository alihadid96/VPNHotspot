package com.vpnhotspot.share.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vpnhotspot.share.AppConfig
import com.vpnhotspot.share.BuildConfig
import com.vpnhotspot.share.R
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.BackTopBar
import com.vpnhotspot.share.ui.components.KeyValue
import com.vpnhotspot.share.ui.components.NavRow
import com.vpnhotspot.share.ui.components.SectionLabel
import com.vpnhotspot.share.ui.theme.Palette

@Composable
private fun InfoPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(containerColor = Palette.Background, topBar = { BackTopBar(title, onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            content()
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(
        text, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun Heading(text: String) {
    Text(
        text, color = Palette.TextPrimary, style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
    )
}

// ───────────────────────────── Help ─────────────────────────────

@Composable
fun HelpScreen(onBack: () -> Unit) = InfoPage("How to connect", onBack) {
    AppCard(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Heading("How it works")
        Paragraph(
            "Android does not let normal (non-root) apps send hotspot traffic into another app's VPN. " +
                "So VPN Hotspot creates its own Wi-Fi hotspot and a proxy on your phone. Every connection " +
                "made through the proxy is forced through your VPN – if the VPN drops, the connection fails " +
                "instead of using your normal internet."
        )
        Paragraph(
            "Devices on this hotspot have NO direct internet. They only reach the internet through the " +
                "proxy, so they can't leak around the VPN."
        )
    }
    SectionLabel("Easiest: Android phones")
    AppCard(Modifier.fillMaxWidth()) {
        Heading("Use \"Join a hotspot\" mode")
        Paragraph("Install VPN Hotspot on the other Android phone too. Join the DIRECT-… Wi-Fi, open the app, switch to \"Join a hotspot\" and tap CONNECT. That's it: no proxy settings, and every app works, including UDP (calls, games). DNS also goes through the VPN.")
    }
    SectionLabel("Other devices (laptops, iPhone)")
    AppCard(Modifier.fillMaxWidth()) {
        Heading("1. Join the Wi-Fi")
        Paragraph("Scan the QR code, or pick the \"DIRECT-…\" network and type the password.")
        Heading("2. Set the proxy")
        Paragraph("Host 192.168.49.1, port 8282 (see the QR screen for your exact values). Or use the automatic proxy URL http://192.168.49.1:8282/proxy.pac.")
        Heading("Android")
        Paragraph("Settings → Wi-Fi → long-press the DIRECT network → Modify / ⚙ → Advanced → Proxy: Manual (or Proxy Auto-Config) → Save.")
        Heading("iPhone / iPad")
        Paragraph("Settings → Wi-Fi → (i) next to the network → Configure Proxy → Manual (Server + Port) or Automatic (URL).")
        Heading("Windows 10 / 11")
        Paragraph("Settings → Network & internet → Proxy → Manual proxy setup → Set up → address and port → Save. Or \"Use setup script\" with the PAC URL.")
        Heading("macOS")
        Paragraph("System Settings → Wi-Fi → Details → Proxies → Web proxy (HTTP) and Secure web proxy (HTTPS), or Automatic proxy configuration with the PAC URL.")
        Heading("Linux")
        Paragraph("Network settings → Proxy → Manual, or set http_proxy / https_proxy. For SOCKS use socks5h:// so DNS also goes through the VPN.")
        Heading("3. Check it")
        Paragraph("Open api.ipify.org on that device. It must show the same VPN IP as this app's dashboard.")
    }
    SectionLabel("Limitations")
    AppCard(Modifier.fillMaxWidth()) {
        Paragraph("• With manual proxy setup: TCP only, and apps that ignore the system proxy get no internet. \"Join a hotspot\" mode on Android has neither limitation.")
        Paragraph("• The VPN must cover VPN Hotspot. If your VPN uses split tunnelling, don't exclude this app.")
        Paragraph("• The hotspot name must start with \"DIRECT-xx-\". This is an Android rule for hotspots made without root.")
        Paragraph("• Wi-Fi must be on. On Android 10–12, Location must also be on. Some phones can't run Wi-Fi Direct at the same time as the system hotspot.")
        Paragraph("• Some manufacturers limit Wi-Fi Direct (number of clients, 5 GHz support). Try 2.4 GHz if a device can't see the hotspot.")
    }
}

// ───────────────────────────── About ─────────────────────────────

@Composable
fun AboutScreen(onBack: () -> Unit, onOpenPrivacy: () -> Unit, onOpenLicenses: () -> Unit) {
    val context = LocalContext.current
    InfoPage("About", onBack) {
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(110.dp))
            Text(
                AppConfig.APP_NAME, color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
                fontSize = 20.sp, textAlign = TextAlign.Center,
            )
            Text("Version ${BuildConfig.VERSION_NAME}", color = Palette.TextSecondary)
            Spacer(Modifier.height(12.dp))
            Text(
                AppConfig.DESCRIPTION, color = Palette.TextSecondary, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SectionLabel("Developer")
        AppCard(Modifier.fillMaxWidth()) {
            KeyValue("Developer", AppConfig.DEVELOPER_NAME)
            KeyValue("Version", BuildConfig.VERSION_NAME)
            KeyValue("Root required", "No")
        }
        SectionLabel("Information")
        AppCard(Modifier.fillMaxWidth()) {
            NavRow(Icons.Filled.PrivacyTip, "Privacy policy", onClick = onOpenPrivacy)
            HorizontalDivider(color = Palette.CardBorder)
            NavRow(Icons.Filled.Description, "Open-source licenses", onClick = onOpenLicenses)
            HorizontalDivider(color = Palette.CardBorder)
            NavRow(Icons.Filled.Email, "Contact developer", AppConfig.DEVELOPER_EMAIL) {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${AppConfig.DEVELOPER_EMAIL}"))
                    .putExtra(Intent.EXTRA_SUBJECT, "${AppConfig.APP_NAME} ${BuildConfig.VERSION_NAME}")
                runCatching { context.startActivity(intent) }
            }
            HorizontalDivider(color = Palette.CardBorder)
            NavRow(Icons.Filled.Code, "Source code", AppConfig.DEVELOPER_WEBSITE) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConfig.DEVELOPER_WEBSITE))) }
            }
        }
    }
}

@Composable
fun PrivacyScreen(onBack: () -> Unit) = InfoPage("Privacy policy", onBack) {
    AppCard(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Heading("Summary")
        Paragraph("VPN Hotspot has no account, no analytics, no ads and no servers of its own. It does not collect, store or sell personal data.")
        Heading("Traffic of connected devices")
        Paragraph("Traffic from devices on the hotspot passes through the proxy on your phone and then through your VPN. The app does not record, inspect or log the websites or content. HTTPS traffic stays encrypted end to end.")
        Heading("Public IP check")
        Paragraph("To verify that the VPN is working, the app sends a plain request to one of these public services: api.ipify.org, ipv4.icanhazip.com, checkip.amazonaws.com. They see your IP address, as any website does. Nothing else is sent.")
        Heading("Data stored on the phone")
        Paragraph("Only your settings (hotspot name, password, port, options) are saved locally on this device. Uninstalling the app deletes them.")
        Heading("Permissions")
        Paragraph("Nearby devices / Location: required by Android to create a Wi-Fi Direct hotspot. The app never reads your location. Notifications: to show sharing status and VPN alerts.")
        Heading("Contact")
        Paragraph("${AppConfig.DEVELOPER_NAME} – ${AppConfig.DEVELOPER_EMAIL}")
    }
}

@Composable
fun LicensesScreen(onBack: () -> Unit) = InfoPage("Open-source licenses", onBack) {
    val libs = listOf(
        "AndroidX (Compose, Activity, Navigation, Lifecycle, Core)" to "Apache License 2.0 – The Android Open Source Project",
        "Kotlin & kotlinx.coroutines" to "Apache License 2.0 – JetBrains s.r.o.",
        "Material Design Icons" to "Apache License 2.0 – Google",
        "ZXing (QR code generation)" to "Apache License 2.0 – ZXing authors",
        "hev-socks5-tunnel (Join mode tunnel engine)" to "MIT License – Copyright (c) 2022 hev",
        "lwIP (used by hev-socks5-tunnel)" to "BSD 3-Clause License – Swedish Institute of Computer Science",
        "libyaml (used by hev-socks5-tunnel)" to "MIT License – Ingy döt Net, Kirill Simonov",
    )
    AppCard(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        libs.forEachIndexed { i, (name, license) ->
            if (i > 0) HorizontalDivider(color = Palette.CardBorder)
            Column(Modifier.padding(vertical = 10.dp)) {
                Text(name, color = Palette.TextPrimary, fontWeight = FontWeight.Medium)
                Text(license, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Paragraph("Apache 2.0: https://www.apache.org/licenses/LICENSE-2.0")
    Paragraph("MIT: https://opensource.org/license/mit")
    Paragraph("BSD 3-Clause: https://opensource.org/license/bsd-3-clause")
}
