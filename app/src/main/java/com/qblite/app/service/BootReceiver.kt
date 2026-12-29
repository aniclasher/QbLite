package com.qblite.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.qblite.app.QbLiteApp
import com.qblite.app.model.Constants

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = QbLiteApp.from(context)
        if (!app.settings.current().startOnBoot) return
        val serviceIntent = Intent(context, TorrentService::class.java).apply {
            action = Constants.ACTION_START_SERVICE
        }
        runCatching {
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }
}
