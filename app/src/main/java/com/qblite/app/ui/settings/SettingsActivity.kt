package com.qblite.app.ui.settings

import android.os.Bundle
import android.text.InputType
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.qblite.app.QbLiteApp
import com.qblite.app.R
import com.qblite.app.databinding.ActivitySettingsBinding
import com.qblite.app.model.Constants
import com.qblite.app.model.ThemeMode

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { finish() }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settingsContainer, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        private lateinit var app: QbLiteApp
        private var savePathPref: Preference? = null

        private val pickDownloadFolder = registerForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            if (uri != null) {
                val resolved = app.safHelper.resolveOrFallbackPath(uri)
                app.settings.setDefaultSavePath(resolved.path)
                savePathPref?.summary = resolved.path
                if (resolved.usedFallback) {
                    Toast.makeText(requireContext(), resolved.message, Toast.LENGTH_LONG).show()
                }
                applyLiveSettings()
            }
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            app = QbLiteApp.from(requireContext())

            setupSavePathPreference()
            setupNumericPreference(Constants.PREF_DOWNLOAD_LIMIT_KBPS, zeroText = "Unlimited", suffix = " KB/s")
            setupNumericPreference(Constants.PREF_UPLOAD_LIMIT_KBPS, zeroText = "Unlimited", suffix = " KB/s")
            setupNumericPreference(Constants.PREF_LISTEN_PORT, zeroText = "Random (auto)", suffix = "")
            setupNumericPreference(Constants.PREF_MAX_ACTIVE_DOWNLOADS)
            setupNumericPreference(Constants.PREF_MAX_ACTIVE_SEEDS)
            setupNumericPreference(Constants.PREF_MAX_ACTIVE_TOTAL)
            setupNumericPreference(Constants.PREF_MAX_CONNECTIONS)

            findPreference<ListPreference>(Constants.PREF_THEME_MODE)?.setOnPreferenceChangeListener { _, newValue ->
                val mode = ThemeMode.fromPrefValue(newValue as? String)
                QbLiteApp.applyThemeMode(mode)
                true
            }

            // Apply all other preference edits live to the engine
            val liveKeys = listOf(
                Constants.PREF_DOWNLOAD_LIMIT_KBPS,
                Constants.PREF_UPLOAD_LIMIT_KBPS,
                Constants.PREF_MAX_ACTIVE_DOWNLOADS,
                Constants.PREF_MAX_ACTIVE_SEEDS,
                Constants.PREF_MAX_ACTIVE_TOTAL,
                Constants.PREF_MAX_CONNECTIONS,
                Constants.PREF_ENABLE_DHT,
                Constants.PREF_ENABLE_PEX,
                Constants.PREF_ENABLE_LSD,
                Constants.PREF_ENABLE_UTP,
                Constants.PREF_ENABLE_UPNP,
                Constants.PREF_ENCRYPTION_MODE,
                Constants.PREF_LISTEN_PORT,
                Constants.PREF_WIFI_ONLY,
                Constants.PREF_BATTERY_SAVER_THROTTLE,
                Constants.PREF_KEEP_AWAKE,
                Constants.PREF_START_ON_BOOT,
                Constants.PREF_PAUSE_ON_EXIT
            )
            liveKeys.forEach { key ->
                findPreference<Preference>(key)?.setOnPreferenceChangeListener { _, _ ->
                    // SettingsRepository updates on SharedPreferences listener; post apply after commit
                    view?.post { applyLiveSettings() }
                    true
                }
            }
        }

        private fun setupSavePathPreference() {
            savePathPref = findPreference<Preference>(Constants.PREF_DOWNLOAD_PATH)?.apply {
                summary = app.settings.getDefaultSavePath()
                setOnPreferenceClickListener {
                    pickDownloadFolder.launch(null)
                    true
                }
            }
        }

        private fun setupNumericPreference(
            key: String,
            zeroText: String? = null,
            suffix: String = ""
        ) {
            val pref = findPreference<EditTextPreference>(key) ?: return
            pref.setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_NUMBER
                editText.setSelection(editText.text.length)
            }
            if (zeroText != null) {
                pref.summaryProvider = Preference.SummaryProvider<EditTextPreference> { p ->
                    val v = p.text?.trim()?.toIntOrNull() ?: 0
                    if (v <= 0) zeroText else "$v$suffix"
                }
            }
        }

        private fun applyLiveSettings() {
            if (!isAdded) return
            app.settings.reloadFromPreferences()
            app.controller.applySettings(app.settings.current())
        }
    }
}
