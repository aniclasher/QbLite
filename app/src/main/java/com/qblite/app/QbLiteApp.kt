package com.qblite.app

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.qblite.app.engine.TorrentEngine
import com.qblite.app.model.ThemeMode
import com.qblite.app.model.TorrentController
import com.qblite.app.storage.RssFeedFetcher
import com.qblite.app.storage.SafStorageHelper
import com.qblite.app.storage.SettingsRepository
import com.qblite.app.storage.TorrentStore
import java.io.File

class QbLiteApp : Application() {

    lateinit var safHelper: SafStorageHelper
        private set

    lateinit var settings: SettingsRepository
        private set

    lateinit var torrentStore: TorrentStore
        private set

    lateinit var rssStore: RssFeedFetcher
        private set

    lateinit var controller: TorrentController
        private set

    override fun onCreate() {
        super.onCreate()
        safHelper = SafStorageHelper(this)
        settings = SettingsRepository(this, safHelper)
        applyThemeMode(settings.current().themeMode)

        val stateDir = File(filesDir, "qblite_state").apply { mkdirs() }
        torrentStore = TorrentStore(stateDir)
        rssStore = RssFeedFetcher(File(stateDir, "rss"))
        controller = TorrentEngine(
            context = this,
            store = torrentStore,
            settingsRepo = settings,
            safHelper = safHelper
        )
    }

    companion object {
        fun from(context: Context): QbLiteApp =
            context.applicationContext as QbLiteApp

        fun applyThemeMode(mode: ThemeMode) {
            val nightMode = when (mode) {
                ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }
}
