package com.vpnhotspot.share.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.data.HotspotBand
import com.vpnhotspot.share.data.HotspotSettings
import com.vpnhotspot.share.data.Phase
import com.vpnhotspot.share.data.SettingsStore
import com.vpnhotspot.share.ui.components.AppCard
import com.vpnhotspot.share.ui.components.BackTopBar
import com.vpnhotspot.share.ui.components.NavRow
import com.vpnhotspot.share.ui.components.SectionLabel
import com.vpnhotspot.share.ui.theme.Palette

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenQr: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    val settings by AppGraph.settings.settings.collectAsStateWithLifecycle()
    val sharing by AppGraph.sharing.collectAsStateWithLifecycle()
    val running = sharing.phase != Phase.IDLE

    var suffix by rememberSaveable { mutableStateOf(settings.nameSuffix) }
    var password by rememberSaveable { mutableStateOf(settings.password) }
    var portText by rememberSaveable { mutableStateOf(settings.proxyPort.toString()) }
    var showPw by rememberSaveable { mutableStateOf(false) }

    val suffixError = HotspotSettings.validateSuffix(settings.prefixCode, suffix)
    val pwError = HotspotSettings.validatePassword(password)
    val port = portText.toIntOrNull()
    val portError = if (port == null || port !in 1024..65535) "Port 1024–65535" else null
    val changed = suffix.trim() != settings.nameSuffix || password != settings.password ||
        port != settings.proxyPort
    val valid = suffixError == null && pwError == null && portError == null

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Palette.Blue,
        unfocusedBorderColor = Palette.CardBorder,
        focusedContainerColor = Palette.Navy,
        unfocusedContainerColor = Palette.Navy,
    )

    Scaffold(containerColor = Palette.Background, topBar = { BackTopBar("Settings", onBack) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            if (running) {
                Text(
                    "The hotspot is running. Changes apply the next time you start it.",
                    color = Palette.Amber, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            SectionLabel("Hotspot")
            AppCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = suffix,
                    onValueChange = { suffix = it.take(22) },
                    label = { Text("Hotspot name") },
                    prefix = { Text("DIRECT-${settings.prefixCode}-", color = Palette.TextSecondary) },
                    singleLine = true,
                    isError = suffixError != null,
                    supportingText = {
                        Text(
                            suffixError ?: "Android requires the \"DIRECT-${settings.prefixCode}\" prefix " +
                                "for hotspots created without root."
                        )
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(63) },
                    label = { Text("Wi-Fi password") },
                    singleLine = true,
                    isError = pwError != null,
                    supportingText = { Text(pwError ?: "WPA2, 8–63 characters") },
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { showPw = !showPw }) {
                                Icon(
                                    if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    if (showPw) "Hide password" else "Show password",
                                )
                            }
                            IconButton(onClick = { password = SettingsStore.generatePassword(); showPw = true }) {
                                Icon(Icons.Filled.Casino, "Generate password")
                            }
                        }
                    },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { v -> portText = v.filter { it.isDigit() }.take(5) },
                    label = { Text("Proxy port") },
                    singleLine = true,
                    isError = portError != null,
                    supportingText = { Text(portError ?: "Devices use this port for HTTP and SOCKS5") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        AppGraph.settings.update {
                            it.copy(nameSuffix = suffix.trim(), password = password, proxyPort = port!!)
                        }
                    },
                    enabled = changed && valid,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Blue),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                ) { Text(if (changed) "Save changes" else "Saved") }
            }

            SectionLabel("Wi-Fi band")
            AppCard(Modifier.fillMaxWidth()) {
                HotspotBand.entries.forEach { band ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { AppGraph.settings.update { it.copy(band = band) } }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.band == band,
                            onClick = { AppGraph.settings.update { it.copy(band = band) } },
                            colors = RadioButtonDefaults.colors(selectedColor = Palette.Blue),
                        )
                        Text(band.label, color = Palette.TextPrimary)
                    }
                }
                Text(
                    "Use 2.4 GHz if a laptop or older phone can't see the hotspot.",
                    color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                )
            }

            SectionLabel("Protection")
            AppCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Auto-resume after VPN reconnects", color = Palette.TextPrimary)
                        Text(
                            "When the VPN drops, sharing always pauses at once. If on, it resumes after the " +
                                "VPN is back and its IP is re-verified. If off, the hotspot stops.",
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Switch(
                        checked = settings.autoResume,
                        onCheckedChange = { v -> AppGraph.settings.update { it.copy(autoResume = v) } },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green),
                    )
                }
            }

            SectionLabel("More")
            AppCard(Modifier.fillMaxWidth()) {
                NavRow(Icons.Filled.QrCode2, "QR code & connection info", onClick = onOpenQr)
                HorizontalDivider(color = Palette.CardBorder)
                NavRow(Icons.Filled.Devices, "Connected devices", "${sharing.connectedCount} now", onOpenDevices)
                HorizontalDivider(color = Palette.CardBorder)
                NavRow(Icons.AutoMirrored.Filled.HelpOutline, "How to connect devices", onClick = onOpenHelp)
                HorizontalDivider(color = Palette.CardBorder)
                NavRow(
                    Icons.Filled.BatteryChargingFull, "Battery optimization",
                    "Set VPN Hotspot to \"Unrestricted\" if sharing stops with the screen off",
                ) {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
                HorizontalDivider(color = Palette.CardBorder)
                NavRow(Icons.Filled.Info, "About", onClick = onOpenAbout)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
