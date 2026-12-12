package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.MainSources
import mob5824.soundtrail.app.integrations.MusicProvider

/**
 * Privacy and wire-format guarantees for opt-in anonymous app analytics (`POST /v1/analytics`).
 */
class AppAnalyticsTest {

    @Test fun `anonymous app analytics sharing is off by default`() {
        assertFalse(AppSettingsPolicy.DEFAULT_SHARE_ANONYMOUS_ANALYTICS)
    }

    @Test fun `every metric key is a fixed snake_case counter identifier`() {
        val wirePattern = Regex("^[a-z][a-z0-9_]{2,31}$")
        val seen = HashSet<String>()
        for (metric in AppMetricKey.entries) {
            assertTrue(
                "Invalid metric wire key: ${metric.wireKey}",
                wirePattern.matches(metric.wireKey)
            )
            assertTrue("Duplicate metric wire key: ${metric.wireKey}", seen.add(metric.wireKey))
            assertEquals(metric, AppMetricKey.fromWireKey(metric.wireKey))
        }
        assertNull(AppMetricKey.fromWireKey("song_title"))
        assertNull(AppMetricKey.fromWireKey(""))
    }

    @Test fun `playback providers map to their coarse source counter`() {
        assertEquals(
            AppMetricKey.PLAYS_YOUTUBE_MUSIC,
            AppMetricKey.forProvider(MusicProvider.YOUTUBE_MUSIC)
        )
        assertEquals(
            AppMetricKey.PLAYS_JELLYFIN,
            AppMetricKey.forProvider(MusicProvider.JELLYFIN)
        )
        assertEquals(
            AppMetricKey.PLAYS_LOCAL_AUDIO,
            AppMetricKey.forProvider(null)
        )
    }

    @Test fun `buildAnonymousPayload emits only the four schema keys and drops non-positive counts`() {
        assertNull(AppAnalyticsPolicy.buildAnonymousPayload("0.1.3", emptyMap()))
        assertNull(
            AppAnalyticsPolicy.buildAnonymousPayload(
                "0.1.3",
                mapOf(AppMetricKey.APP_LAUNCHES to 0, AppMetricKey.PINS_CREATED to -2)
            )
        )

        val payload = AppAnalyticsPolicy.buildAnonymousPayload(
            appVersion = "0.1.3",
            pending = mapOf(
                AppMetricKey.APP_LAUNCHES to 3,
                AppMetricKey.PLAYS_YOUTUBE_MUSIC to 14,
                AppMetricKey.PINS_CREATED to 0
            )
        )
        assertNotNull(payload)
        val keys = HashSet<String>()
        val iter = payload!!.keys()
        while (iter.hasNext()) keys.add(iter.next())
        assertEquals(setOf("schema", "appVersion", "platform", "metrics"), keys)
        assertEquals(1, payload.getInt("schema"))
        assertEquals("0.1.3", payload.getString("appVersion"))
        assertEquals("android", payload.getString("platform"))

        val metrics = payload.getJSONObject("metrics")
        assertEquals(2, metrics.length())
        assertEquals(3, metrics.getInt("app_launches"))
        assertEquals(14, metrics.getInt("plays_youtube_music"))
        assertFalse(metrics.has("pins_created"))
    }

    @Test fun `buildAnonymousPayload clamps large deltas and sanitizes malformed version strings`() {
        val payload = AppAnalyticsPolicy.buildAnonymousPayload(
            appVersion = "0.1.3 (custom build with spaces)",
            pending = mapOf(AppMetricKey.SEARCHES_RUN to 99_999)
        )
        assertNotNull(payload)
        assertEquals("unknown", payload!!.getString("appVersion"))
        assertEquals(
            AppAnalyticsPolicy.MAX_DELTA_PER_METRIC,
            payload.getJSONObject("metrics").getInt("searches_run")
        )
    }

    @Test fun `shouldAutoFlush respects opt-in flag, batch threshold, and minimum interval`() {
        val smallBatch = mapOf(AppMetricKey.APP_LAUNCHES to 2)
        val largeBatch = mapOf(
            AppMetricKey.APP_LAUNCHES to 4,
            AppMetricKey.PLAYS_YOUTUBE_MUSIC to 7
        )
        val now = 1_800_000_000_000L

        assertFalse(
            AppAnalyticsPolicy.shouldAutoFlush(
                enabled = false,
                pending = largeBatch,
                lastFlushAtMs = 0L,
                nowMs = now,
                force = true
            )
        )
        assertFalse(
            AppAnalyticsPolicy.shouldAutoFlush(
                enabled = true,
                pending = emptyMap(),
                lastFlushAtMs = 0L,
                nowMs = now,
                force = true
            )
        )
        assertFalse(
            AppAnalyticsPolicy.shouldAutoFlush(
                enabled = true,
                pending = smallBatch,
                lastFlushAtMs = now - 60_000L,
                nowMs = now
            )
        )
        assertTrue(
            AppAnalyticsPolicy.shouldAutoFlush(
                enabled = true,
                pending = smallBatch,
                lastFlushAtMs = now - AppAnalyticsPolicy.FLUSH_MIN_INTERVAL_MS,
                nowMs = now
            )
        )
        assertTrue(
            AppAnalyticsPolicy.shouldAutoFlush(
                enabled = true,
                pending = largeBatch,
                lastFlushAtMs = now - 5_000L,
                nowMs = now
            )
        )
    }

    @Test fun `submitAnonymousAnalytics sends no bearer token so counts are never tied to an account`() {
        val body = MainSources.bodyOf(
            MainSources.read("sync/CloudSyncService.kt"),
            "suspend fun submitAnonymousAnalytics("
        ) ?: throw AssertionError("could not find submitAnonymousAnalytics in CloudSyncService.kt")
        assertTrue(body.contains("\"/v1/analytics\""))
        assertTrue(
            "submitAnonymousAnalytics must omit the account token",
            body.contains("token = null")
        )
    }
}
