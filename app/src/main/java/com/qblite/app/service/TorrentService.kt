package com.qblite.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.qblite.app.QbLiteApp
import com.qblite.app.model.Constants
import com.qblite.app.model.EngineSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class TorrentService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): TorrentService = this@TorrentService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: QbLiteApp
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var networkMonitor: NetworkMonitor
    private lateinit var batterySaverObserver: BatterySaverObserver

    private var wakeLock: PowerManager.WakeLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var lastNotifyMs: Long = 0L
    private var startedForeground = false
    private var isShuttingDown = false

    override fun onCreate() {
        super.onCreate()
        app = QbLiteApp.from(this)
        notificationHelper = NotificationHelper(this)
        notificationHelper.ensureChannels()

        networkMonitor = NetworkMonitor(this)
        batterySaverObserver = BatterySaverObserver(this)
        networkMonitor.start()
        batterySaverObserver.start()

        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QbLite::ActiveTransfer").apply {
            setReferenceCounted(false)
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifiManager.createMulticastLock("QbLite::LsdMulticast").apply {
            setReferenceCounted(false)
        }

        app.controller.start()
        promoteToForeground()
        observeSignals()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startedForeground) {
            promoteToForeground()
        }
        when (intent?.action) {
            Constants.ACTION_PAUSE_ALL -> app.controller.pauseAll()
            Constants.ACTION_RESUME_ALL -> app.controller.resumeAll()
            Constants.ACTION_EXIT_APP -> {
                handleExit()
                return START_NOT_STICKY
            }
            Constants.ACTION_START_SERVICE, null -> {
                app.controller.start()
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15/16 dataSync foreground service quota reached: persist resume data and stop cleanly.
        gracefulStop(pauseAllFirst = false)
    }

    override fun onTimeout(startId: Int) {
        gracefulStop(pauseAllFirst = false)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isShuttingDown) {
            app.controller.saveResumeDataNow()
        }
        releaseWakeLock()
        releaseMulticastLock()
        networkMonitor.stop()
        batterySaverObserver.stop()
        serviceScope.cancel()
    }

    private fun promoteToForeground() {
        val notification = notificationHelper.buildServiceNotification(app.controller.sessionStats.value)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, Constants.NOTIFICATION_ID_SERVICE, notification, type)
            startedForeground = true
        }
    }

    private fun observeSignals() {
        serviceScope.launch {
            app.controller.sessionStats.collectLatest { stats ->
                val now = System.currentTimeMillis()
                if (now - lastNotifyMs >= 950L) {
                    lastNotifyMs = now
                    notificationHelper.updateServiceNotification(stats)
                }
                updateLocks(
                    settings = app.settings.current(),
                    hasActive = stats.activeTorrents > 0 && !stats.wifiOnlyPaused,
                    onWifi = networkMonitor.state.value.onWifiOrEthernet
                )
            }
        }

        serviceScope.launch {
            combine(
                app.settings.settingsFlow,
                networkMonitor.state,
                batterySaverObserver.isPowerSaveMode
            ) { settings, net, powerSave ->
                Triple(settings, net, powerSave)
            }.collectLatest { (settings, net, powerSave) ->
                app.controller.applySettings(settings)
                val wifiPaused = settings.wifiOnly && !net.onWifiOrEthernet
                app.controller.setWifiOnlyPaused(wifiPaused)
                val saverActive = settings.batterySaverThrottle && powerSave
                app.controller.setBatterySaverActive(saverActive)
                updateLocks(
                    settings = settings,
                    hasActive = app.controller.hasActiveTorrents() && !wifiPaused,
                    onWifi = net.onWifiOrEthernet
                )
                notificationHelper.updateServiceNotification(app.controller.sessionStats.value)
            }
        }
    }

    private fun updateLocks(settings: EngineSettings, hasActive: Boolean, onWifi: Boolean) {
        if (settings.keepAwakeWhileActive && hasActive) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
        }

        if (settings.enableLsd && onWifi && hasActive) {
            acquireMulticastLock()
        } else {
            releaseMulticastLock()
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(10 * 60 * 1000L) // Renewed automatically while active; capped at 10m
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            val wl = wakeLock ?: return
            if (wl.isHeld) wl.release()
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val ml = multicastLock ?: return
            if (!ml.isHeld) ml.acquire()
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            val ml = multicastLock ?: return
            if (ml.isHeld) ml.release()
        }
    }

    private fun handleExit() {
        val pauseFirst = app.settings.current().pauseAllOnExit
        gracefulStop(pauseAllFirst = pauseFirst)
    }

    private fun gracefulStop(pauseAllFirst: Boolean) {
        isShuttingDown = true
        if (pauseAllFirst) {
            app.controller.pauseAll()
        }
        app.controller.shutdown(saveOnly = false)
        releaseWakeLock()
        releaseMulticastLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, TorrentService::class.java).apply {
                action = Constants.ACTION_START_SERVICE
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, TorrentService::class.java).apply {
                this.action = action
            }
            runCatching { context.startService(intent) }
        }
    }
}
