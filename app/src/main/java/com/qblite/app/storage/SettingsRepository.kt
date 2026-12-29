package com.qblite.app.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.qblite.app.model.Constants
import com.qblite.app.model.EncryptionMode
import com.qblite.app.model.EngineSettings
import com.qblite.app.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(
    context: Context,
    private val safHelper: SafStorageHelper
) {
    private val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
    private val _settingsFlow = MutableStateFlow(readFromPrefs())
    val settingsFlow: StateFlow<EngineSettings> = _settingsFlow.asStateFlow()

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _settingsFlow.value = readFromPrefs()
    }

    init {
        if (prefs.getString(Constants.PREF_DOWNLOAD_PATH, "").isNullOrBlank()) {
            val defaultDir = safHelper.defaultDownloadDirectory().absolutePath
            prefs.edit().putString(Constants.PREF_DOWNLOAD_PATH, defaultDir).apply()
            _settingsFlow.value = readFromPrefs()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun current(): EngineSettings = _settingsFlow.value

    fun reloadFromPreferences() {
        _settingsFlow.value = readFromPrefs()
    }

    fun getDefaultSavePath(): String {
        val stored = prefs.getString(Constants.PREF_DOWNLOAD_PATH, "").orEmpty()
        return safHelper.ensureWritableDirectory(stored).absolutePath
    }

    fun setDefaultSavePath(path: String) {
        val resolved = safHelper.ensureWritableDirectory(path).absolutePath
        prefs.edit().putString(Constants.PREF_DOWNLOAD_PATH, resolved).apply()
        _settingsFlow.value = readFromPrefs()
    }

    fun update(transform: (EngineSettings) -> EngineSettings): EngineSettings {
        val next = transform(_settingsFlow.value)
        writeToPrefs(next)
        _settingsFlow.value = next
        return next
    }

    private fun readFromPrefs(): EngineSettings {
        val defaultDir = safHelper.defaultDownloadDirectory().absolutePath
        val rawPath = prefs.getString(Constants.PREF_DOWNLOAD_PATH, defaultDir).orEmpty()
        return EngineSettings(
            defaultSavePath = rawPath.ifBlank { defaultDir },
            downloadLimitKbps = readIntPref(Constants.PREF_DOWNLOAD_LIMIT_KBPS, 0, min = 0),
            uploadLimitKbps = readIntPref(Constants.PREF_UPLOAD_LIMIT_KBPS, 0, min = 0),
            maxActiveDownloads = readIntPref(Constants.PREF_MAX_ACTIVE_DOWNLOADS, 3, min = 1, max = 50),
            maxActiveSeeds = readIntPref(Constants.PREF_MAX_ACTIVE_SEEDS, 3, min = 0, max = 50),
            maxActiveTotal = readIntPref(Constants.PREF_MAX_ACTIVE_TOTAL, 6, min = 1, max = 100),
            maxConnections = readIntPref(Constants.PREF_MAX_CONNECTIONS, 200, min = 10, max = 2000),
            enableDht = prefs.getBoolean(Constants.PREF_ENABLE_DHT, true),
            enablePex = prefs.getBoolean(Constants.PREF_ENABLE_PEX, true),
            enableLsd = prefs.getBoolean(Constants.PREF_ENABLE_LSD, true),
            enableUtp = prefs.getBoolean(Constants.PREF_ENABLE_UTP, true),
            enableUpnp = prefs.getBoolean(Constants.PREF_ENABLE_UPNP, true),
            encryptionMode = EncryptionMode.fromPrefValue(
                prefs.getString(Constants.PREF_ENCRYPTION_MODE, EncryptionMode.PREFER.prefValue)
            ),
            listenPort = readIntPref(Constants.PREF_LISTEN_PORT, 6881, min = 0, max = 65535),
            wifiOnly = prefs.getBoolean(Constants.PREF_WIFI_ONLY, false),
            batterySaverThrottle = prefs.getBoolean(Constants.PREF_BATTERY_SAVER_THROTTLE, true),
            keepAwakeWhileActive = prefs.getBoolean(Constants.PREF_KEEP_AWAKE, true),
            startOnBoot = prefs.getBoolean(Constants.PREF_START_ON_BOOT, false),
            pauseAllOnExit = prefs.getBoolean(Constants.PREF_PAUSE_ON_EXIT, false),
            themeMode = ThemeMode.fromPrefValue(
                prefs.getString(Constants.PREF_THEME_MODE, ThemeMode.DARK.prefValue)
            )
        )
    }

    private fun writeToPrefs(s: EngineSettings) {
        prefs.edit()
            .putString(Constants.PREF_DOWNLOAD_PATH, s.defaultSavePath)
            .putString(Constants.PREF_DOWNLOAD_LIMIT_KBPS, s.downloadLimitKbps.toString())
            .putString(Constants.PREF_UPLOAD_LIMIT_KBPS, s.uploadLimitKbps.toString())
            .putString(Constants.PREF_MAX_ACTIVE_DOWNLOADS, s.maxActiveDownloads.toString())
            .putString(Constants.PREF_MAX_ACTIVE_SEEDS, s.maxActiveSeeds.toString())
            .putString(Constants.PREF_MAX_ACTIVE_TOTAL, s.maxActiveTotal.toString())
            .putString(Constants.PREF_MAX_CONNECTIONS, s.maxConnections.toString())
            .putBoolean(Constants.PREF_ENABLE_DHT, s.enableDht)
            .putBoolean(Constants.PREF_ENABLE_PEX, s.enablePex)
            .putBoolean(Constants.PREF_ENABLE_LSD, s.enableLsd)
            .putBoolean(Constants.PREF_ENABLE_UTP, s.enableUtp)
            .putBoolean(Constants.PREF_ENABLE_UPNP, s.enableUpnp)
            .putString(Constants.PREF_ENCRYPTION_MODE, s.encryptionMode.prefValue)
            .putString(Constants.PREF_LISTEN_PORT, s.listenPort.toString())
            .putBoolean(Constants.PREF_WIFI_ONLY, s.wifiOnly)
            .putBoolean(Constants.PREF_BATTERY_SAVER_THROTTLE, s.batterySaverThrottle)
            .putBoolean(Constants.PREF_KEEP_AWAKE, s.keepAwakeWhileActive)
            .putBoolean(Constants.PREF_START_ON_BOOT, s.startOnBoot)
            .putBoolean(Constants.PREF_PAUSE_ON_EXIT, s.pauseAllOnExit)
            .putString(Constants.PREF_THEME_MODE, s.themeMode.prefValue)
            .apply()
    }

    /**
     * PreferenceFragmentCompat EditTextPreference persists values as Strings, whereas
     * programmatic updates might write Ints. Handle both safely.
     */
    private fun readIntPref(key: String, default: Int, min: Int = Int.MIN_VALUE, max: Int = Int.MAX_VALUE): Int {
        val raw = try {
            prefs.getString(key, null)?.trim()?.toIntOrNull()
        } catch (_: ClassCastException) {
            try {
                prefs.getInt(key, default)
            } catch (_: Exception) {
                default
            }
        }
        return (raw ?: default).coerceIn(min, max)
    }
}
