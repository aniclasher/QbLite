package com.qblite.app.model

object Constants {
    const val EXTRA_INFO_HASH = "com.qblite.app.extra.INFO_HASH"

    const val ACTION_START_SERVICE = "com.qblite.app.action.START_SERVICE"
    const val ACTION_PAUSE_ALL = "com.qblite.app.action.PAUSE_ALL"
    const val ACTION_RESUME_ALL = "com.qblite.app.action.RESUME_ALL"
    const val ACTION_EXIT_APP = "com.qblite.app.action.EXIT_APP"

    const val NOTIFICATION_CHANNEL_SERVICE = "qblite_service_channel"
    const val NOTIFICATION_CHANNEL_COMPLETE = "qblite_complete_channel"
    const val NOTIFICATION_ID_SERVICE = 1001
    const val NOTIFICATION_ID_COMPLETE_BASE = 2000

    const val TAG_SEPARATOR = ","
    const val PREFS_NAME = "qblite_prefs"

    // SharedPreference keys matching res/xml/preferences.xml
    const val PREF_DOWNLOAD_PATH = "pref_download_path"
    const val PREF_DOWNLOAD_LIMIT_KBPS = "pref_download_limit_kbps"
    const val PREF_UPLOAD_LIMIT_KBPS = "pref_upload_limit_kbps"
    const val PREF_MAX_ACTIVE_DOWNLOADS = "pref_max_active_downloads"
    const val PREF_MAX_ACTIVE_SEEDS = "pref_max_active_seeds"
    const val PREF_MAX_ACTIVE_TOTAL = "pref_max_active_total"
    const val PREF_MAX_CONNECTIONS = "pref_max_connections"
    const val PREF_ENABLE_DHT = "pref_enable_dht"
    const val PREF_ENABLE_PEX = "pref_enable_pex"
    const val PREF_ENABLE_LSD = "pref_enable_lsd"
    const val PREF_ENABLE_UTP = "pref_enable_utp"
    const val PREF_ENABLE_UPNP = "pref_enable_upnp"
    const val PREF_ENCRYPTION_MODE = "pref_encryption_mode"
    const val PREF_LISTEN_PORT = "pref_listen_port"
    const val PREF_WIFI_ONLY = "pref_wifi_only"
    const val PREF_BATTERY_SAVER_THROTTLE = "pref_battery_saver_throttle"
    const val PREF_KEEP_AWAKE = "pref_keep_awake"
    const val PREF_START_ON_BOOT = "pref_start_on_boot"
    const val PREF_PAUSE_ON_EXIT = "pref_pause_on_exit"
    const val PREF_THEME_MODE = "pref_theme_mode"
}
