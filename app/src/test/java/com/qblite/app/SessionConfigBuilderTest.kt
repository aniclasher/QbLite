package com.qblite.app

import com.qblite.app.engine.SessionConfigBuilder
import com.qblite.app.model.EncryptionMode
import com.qblite.app.model.EngineSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionConfigBuilderTest {

    @Test
    fun kbpsToBps_handlesZeroAndOverflow() {
        assertEquals(0, SessionConfigBuilder.kbpsToBps(0))
        assertEquals(0, SessionConfigBuilder.kbpsToBps(-5))
        assertEquals(1024 * 500, SessionConfigBuilder.kbpsToBps(500))
        assertEquals(Int.MAX_VALUE, SessionConfigBuilder.kbpsToBps(Int.MAX_VALUE))
    }

    @Test
    fun buildSnapshot_normalModeMapsAllFields() {
        val settings = EngineSettings(
            downloadLimitKbps = 2048,
            uploadLimitKbps = 512,
            maxActiveDownloads = 4,
            maxActiveSeeds = 2,
            maxActiveTotal = 6,
            maxConnections = 240,
            enableDht = true,
            enableLsd = true,
            enableUpnp = true,
            enableUtp = true,
            encryptionMode = EncryptionMode.REQUIRE,
            listenPort = 51413
        )
        val snap = SessionConfigBuilder.buildSnapshot(settings, batterySaverActive = false)
        assertEquals(2048 * 1024, snap.downloadRateLimitBps)
        assertEquals(512 * 1024, snap.uploadRateLimitBps)
        assertEquals(4, snap.activeDownloads)
        assertEquals(2, snap.activeSeeds)
        assertEquals(6, snap.activeLimit)
        assertEquals(240, snap.connectionsLimit)
        assertTrue(snap.enableDht)
        assertTrue(snap.enableLsd)
        assertTrue(snap.enableUpnp)
        assertTrue(snap.enableNatPmp)
        assertTrue(snap.enableUtp)
        assertEquals(SessionConfigBuilder.ENC_POLICY_FORCED, snap.inEncPolicy)
        assertEquals(SessionConfigBuilder.ENC_POLICY_FORCED, snap.outEncPolicy)
        assertEquals(SessionConfigBuilder.ENC_LEVEL_RC4, snap.allowedEncLevel)
        assertTrue(snap.listenInterfaces.contains(":51413"))
        assertEquals(SessionConfigBuilder.NORMAL_MAX_QUEUED_DISK_BYTES, snap.maxQueuedDiskBytes)
    }

    @Test
    fun buildSnapshot_batterySaverThrottlesConnectionsAndDisablesDhtLsd() {
        val settings = EngineSettings(
            maxConnections = 300,
            maxActiveDownloads = 5,
            maxActiveSeeds = 5,
            maxActiveTotal = 10,
            enableDht = true,
            enableLsd = true,
            encryptionMode = EncryptionMode.DISABLE
        )
        val snap = SessionConfigBuilder.buildSnapshot(settings, batterySaverActive = true)
        assertTrue(snap.connectionsLimit <= 80)
        assertTrue(snap.activeDownloads <= 2)
        assertTrue(snap.activeSeeds <= 1)
        assertTrue(snap.activeLimit <= 3)
        assertFalse(snap.enableDht)
        assertFalse(snap.enableLsd)
        assertEquals(SessionConfigBuilder.ENC_POLICY_DISABLED, snap.inEncPolicy)
        assertEquals(SessionConfigBuilder.ENC_LEVEL_PLAINTEXT, snap.allowedEncLevel)
        assertEquals(SessionConfigBuilder.SAVER_MAX_QUEUED_DISK_BYTES, snap.maxQueuedDiskBytes)
    }
}
