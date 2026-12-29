package com.qblite.app.engine

import com.qblite.app.model.EncryptionMode
import com.qblite.app.model.EngineSettings
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.swig.settings_pack

/**
 * Pure-JVM configuration snapshot computed from [EngineSettings] and mobile power state.
 * Keeps business logic 100% unit-testable without loading native libtorrent4j libraries.
 */
data class SessionConfigSnapshot(
    val downloadRateLimitBps: Int,
    val uploadRateLimitBps: Int,
    val activeDownloads: Int,
    val activeSeeds: Int,
    val activeLimit: Int,
    val connectionsLimit: Int,
    val connectionSpeed: Int,
    val maxQueuedDiskBytes: Int,
    val alertQueueSize: Int,
    val enableDht: Boolean,
    val enableLsd: Boolean,
    val enableUpnp: Boolean,
    val enableNatPmp: Boolean,
    val enableUtp: Boolean,
    val inEncPolicy: Int,
    val outEncPolicy: Int,
    val allowedEncLevel: Int,
    val preferRc4: Boolean,
    val listenInterfaces: String,
    val userAgent: String,
    val dhtBootstrapNodes: String,
    val allowMultipleConnectionsPerIp: Boolean
)

object SessionConfigBuilder {
    const val DEFAULT_USER_AGENT = "QbLite/1.0.0"
    const val DEFAULT_DHT_BOOTSTRAP_NODES =
        "router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881,dht.aelitis.com:6881"

    // Low-RAM mobile disk queue budget (2 MiB normal, 1 MiB battery saver)
    const val NORMAL_MAX_QUEUED_DISK_BYTES = 2 * 1024 * 1024
    const val SAVER_MAX_QUEUED_DISK_BYTES = 1024 * 1024

    // settings_pack::enc_policy integer values (matches libtorrent 2.x)
    const val ENC_POLICY_FORCED = 0
    const val ENC_POLICY_ENABLED = 1
    const val ENC_POLICY_DISABLED = 2

    // settings_pack::enc_level integer values
    const val ENC_LEVEL_PLAINTEXT = 1
    const val ENC_LEVEL_RC4 = 2
    const val ENC_LEVEL_BOTH = 3

    fun buildSnapshot(
        settings: EngineSettings,
        batterySaverActive: Boolean = false
    ): SessionConfigSnapshot {
        val dlBps = kbpsToBps(settings.downloadLimitKbps)
        val ulBps = kbpsToBps(settings.uploadLimitKbps)

        val effectiveConnections = if (batterySaverActive) {
            (settings.maxConnections / 2).coerceIn(20, 80)
        } else {
            settings.maxConnections.coerceIn(10, 2000)
        }

        val effectiveActiveDownloads = if (batterySaverActive) {
            settings.maxActiveDownloads.coerceIn(1, 2)
        } else {
            settings.maxActiveDownloads.coerceIn(1, 50)
        }

        val effectiveActiveSeeds = if (batterySaverActive) {
            settings.maxActiveSeeds.coerceIn(0, 1)
        } else {
            settings.maxActiveSeeds.coerceIn(0, 50)
        }

        val effectiveActiveTotal = if (batterySaverActive) {
            settings.maxActiveTotal.coerceIn(1, 3)
        } else {
            settings.maxActiveTotal.coerceIn(1, 100)
        }

        val (inEnc, outEnc, encLevel, preferRc4) = when (settings.encryptionMode) {
            EncryptionMode.PREFER -> EncTuple(ENC_POLICY_ENABLED, ENC_POLICY_ENABLED, ENC_LEVEL_BOTH, true)
            EncryptionMode.REQUIRE -> EncTuple(ENC_POLICY_FORCED, ENC_POLICY_FORCED, ENC_LEVEL_RC4, true)
            EncryptionMode.DISABLE -> EncTuple(ENC_POLICY_DISABLED, ENC_POLICY_DISABLED, ENC_LEVEL_PLAINTEXT, false)
        }

        val port = settings.listenPort.coerceIn(0, 65535)
        val listenInterfaces = "0.0.0.0:$port,[::]:$port"

        return SessionConfigSnapshot(
            downloadRateLimitBps = dlBps,
            uploadRateLimitBps = ulBps,
            activeDownloads = effectiveActiveDownloads,
            activeSeeds = effectiveActiveSeeds,
            activeLimit = effectiveActiveTotal,
            connectionsLimit = effectiveConnections,
            connectionSpeed = if (batterySaverActive) 8 else 25,
            maxQueuedDiskBytes = if (batterySaverActive) SAVER_MAX_QUEUED_DISK_BYTES else NORMAL_MAX_QUEUED_DISK_BYTES,
            alertQueueSize = 1000,
            enableDht = settings.enableDht && !batterySaverActive,
            enableLsd = settings.enableLsd && !batterySaverActive,
            enableUpnp = settings.enableUpnp,
            enableNatPmp = settings.enableUpnp,
            enableUtp = settings.enableUtp,
            inEncPolicy = inEnc,
            outEncPolicy = outEnc,
            allowedEncLevel = encLevel,
            preferRc4 = preferRc4,
            listenInterfaces = listenInterfaces,
            userAgent = DEFAULT_USER_AGENT,
            dhtBootstrapNodes = DEFAULT_DHT_BOOTSTRAP_NODES,
            allowMultipleConnectionsPerIp = false
        )
    }

    fun buildSettingsPack(
        settings: EngineSettings,
        batterySaverActive: Boolean = false
    ): SettingsPack {
        val snap = buildSnapshot(settings, batterySaverActive)
        val pack = SettingsPack()

        pack.setInteger(settings_pack.int_types.download_rate_limit.swigValue(), snap.downloadRateLimitBps)
        pack.setInteger(settings_pack.int_types.upload_rate_limit.swigValue(), snap.uploadRateLimitBps)
        pack.setInteger(settings_pack.int_types.active_downloads.swigValue(), snap.activeDownloads)
        pack.setInteger(settings_pack.int_types.active_seeds.swigValue(), snap.activeSeeds)
        pack.setInteger(settings_pack.int_types.active_limit.swigValue(), snap.activeLimit)
        pack.setInteger(settings_pack.int_types.connections_limit.swigValue(), snap.connectionsLimit)
        pack.setInteger(settings_pack.int_types.connection_speed.swigValue(), snap.connectionSpeed)
        pack.setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), snap.maxQueuedDiskBytes)
        pack.setInteger(settings_pack.int_types.alert_queue_size.swigValue(), snap.alertQueueSize)

        pack.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), snap.enableDht)
        pack.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), snap.enableLsd)
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), snap.enableUpnp)
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), snap.enableNatPmp)
        pack.setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), snap.enableUtp)
        pack.setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), snap.enableUtp)
        pack.setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.prefer_rc4.swigValue(), snap.preferRc4)
        pack.setBoolean(
            settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(),
            snap.allowMultipleConnectionsPerIp
        )

        pack.setInteger(settings_pack.int_types.in_enc_policy.swigValue(), snap.inEncPolicy)
        pack.setInteger(settings_pack.int_types.out_enc_policy.swigValue(), snap.outEncPolicy)
        pack.setInteger(settings_pack.int_types.allowed_enc_level.swigValue(), snap.allowedEncLevel)

        pack.setString(settings_pack.string_types.listen_interfaces.swigValue(), snap.listenInterfaces)
        pack.setString(settings_pack.string_types.user_agent.swigValue(), snap.userAgent)
        pack.setString(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), snap.dhtBootstrapNodes)

        return pack
    }

    fun kbpsToBps(kbps: Int): Int {
        if (kbps <= 0) return 0
        val bps = kbps.toLong() * 1024L
        return bps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private data class EncTuple(
        val inPolicy: Int,
        val outPolicy: Int,
        val level: Int,
        val preferRc4: Boolean
    )
}
