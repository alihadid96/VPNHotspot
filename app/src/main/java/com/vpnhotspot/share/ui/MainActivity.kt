package com.vpnhotspot.share.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.vpnhotspot.share.AppGraph
import com.vpnhotspot.share.data.Phase
import com.vpnhotspot.share.ui.screens.AboutScreen
import com.vpnhotspot.share.ui.screens.DevicesScreen
import com.vpnhotspot.share.ui.screens.HelpScreen
import com.vpnhotspot.share.ui.screens.HomeScreen
import com.vpnhotspot.share.ui.screens.LicensesScreen
import com.vpnhotspot.share.ui.screens.PrivacyScreen
import com.vpnhotspot.share.ui.screens.QrScreen
import com.vpnhotspot.share.ui.screens.SettingsScreen
import com.vpnhotspot.share.ui.theme.Palette
import com.vpnhotspot.share.ui.theme.VpnHotspotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VpnHotspotTheme {
                Box(Modifier.fillMaxSize().background(Palette.Background)) { AppNav() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh the public IP when the user comes back (e.g. after connecting the VPN).
        if (AppGraph.sharing.value.phase == Phase.IDLE) AppGraph.checkIp()
    }
}

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(
        navController = nav,
        startDestination = "home",
        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
    ) {
        composable("home") {
            HomeScreen(
                onOpenSettings = { nav.navigate("settings") },
                onOpenQr = { nav.navigate("qr") },
                onOpenDevices = { nav.navigate("devices") },
                onOpenHelp = { nav.navigate("help") },
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = back,
                onOpenQr = { nav.navigate("qr") },
                onOpenDevices = { nav.navigate("devices") },
                onOpenHelp = { nav.navigate("help") },
                onOpenAbout = { nav.navigate("about") },
            )
        }
        composable("qr") { QrScreen(onBack = back) }
        composable("devices") { DevicesScreen(onBack = back) }
        composable("help") { HelpScreen(onBack = back) }
        composable("about") {
            AboutScreen(
                onBack = back,
                onOpenPrivacy = { nav.navigate("privacy") },
                onOpenLicenses = { nav.navigate("licenses") },
            )
        }
        composable("privacy") { PrivacyScreen(onBack = back) }
        composable("licenses") { LicensesScreen(onBack = back) }
    }
}
