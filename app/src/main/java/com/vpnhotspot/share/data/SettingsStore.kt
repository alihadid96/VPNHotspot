package com.vpnhotspot.share.data

import android.content.Context
import com.vpnhotspot.share.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.SecureRandom

/** Wi-Fi Direct band choice, mapped to WifiP2pConfig.GROUP_OWNER_BAND_* values. */
enum class HotspotBand(val label: String, val p2pValue: Int) {
    AUTO("Auto", 0),
    GHZ_2("2.4 GHz (most compatible)", 1),
    GHZ_5("5 GHz (faster)", 2),
}

data class HotspotSettings(
    /** Two characters required by Android after "DIRECT-". Generated once. */
    val prefixCode: String,
    /** User-editable part of the hotspot name. */
    val nameSuffix: String,
    val password: String,
    val band: HotspotBand,
    val proxyPort: Int,
    val autoResume: Boolean,
) {
    /** Full Wi-Fi network name. Android requires the "DIRECT-xy" prefix for non-root hotspots. */
    val ssid: String get() = buildSsid(prefixCode, nameSuffix)

    companion object {
        const val MAX_SSID_BYTES = 32

        fun buildSsid(code: String, suffix: String): String {
            val clean = suffix.trim()
            return if (clean.isEmpty()) "DIRECT-$code" else "DIRECT-$code-$clean"
        }

        /** Returns an error message, or null if valid. */
        fun validateSuffix(code: String, suffix: String): String? {
            val ssid = buildSsid(code, suffix)
            if (ssid.toByteArray(Charsets.UTF_8).size > MAX_SSID_BYTES) {
                return "Name too long (max ${MAX_SSID_BYTES - 10} characters)"
            }
            return null
        }

        /** WPA2 passphrase: 8–63 printable ASCII characters. */
        fun validatePassword(pw: String): String? = when {
            pw.length < 8 -> "At least 8 characters"
            pw.length > 63 -> "At most 63 characters"
            pw.any { it.code < 32 || it.code > 126 } -> "Use standard letters, numbers and symbols only"
            else -> null
        }
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("hotspot_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<HotspotSettings> = _settings

    private fun load(): HotspotSettings {
        var code = prefs.getString(KEY_CODE, null)
        var password = prefs.getString(KEY_PASSWORD, null)
        if (code == null || password == null) {
            code = code ?: randomString(2, ALNUM)
            password = password ?: generatePassword()
            prefs.edit().putString(KEY_CODE, code).putString(KEY_PASSWORD, password).apply()
        }
        val band = runCatching {
            HotspotBand.valueOf(prefs.getString(KEY_BAND, HotspotBand.GHZ_2.name)!!)
        }.getOrDefault(HotspotBand.GHZ_2)
        return HotspotSettings(
            prefixCode = code,
            nameSuffix = prefs.getString(KEY_SUFFIX, "VPNHotspot")!!,
            password = password,
            band = band,
            proxyPort = prefs.getInt(KEY_PORT, AppConfig.DEFAULT_PROXY_PORT),
            autoResume = prefs.getBoolean(KEY_AUTO_RESUME, true),
        )
    }

    fun update(transform: (HotspotSettings) -> HotspotSettings) {
        val s = transform(_settings.value)
        prefs.edit()
            .putString(KEY_CODE, s.prefixCode)
            .putString(KEY_SUFFIX, s.nameSuffix)
            .putString(KEY_PASSWORD, s.password)
            .putString(KEY_BAND, s.band.name)
            .putInt(KEY_PORT, s.proxyPort)
            .putBoolean(KEY_AUTO_RESUME, s.autoResume)
            .apply()
        _settings.value = s
    }

    companion object {
        private const val KEY_CODE = "prefix_code"
        private const val KEY_SUFFIX = "name_suffix"
        private const val KEY_PASSWORD = "password"
        private const val KEY_BAND = "band"
        private const val KEY_PORT = "proxy_port"
        private const val KEY_AUTO_RESUME = "auto_resume"

        private const val ALNUM = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        private val random = SecureRandom()

        fun randomString(len: Int, alphabet: String): String =
            buildString { repeat(len) { append(alphabet[random.nextInt(alphabet.length)]) } }

        fun generatePassword(): String = randomString(12, ALNUM)
    }
}
