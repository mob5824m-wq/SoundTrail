package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64

class ReleaseNotesTest {

    @Test fun `release notes show after an update and stay quiet on fresh installs or same version`() {
        // Fresh install with no prior data -> do not show "after update" dialog.
        assertFalse(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 0L,
                currentVersionCode = 32L,
                hasExistingData = false
            )
        )
        // Existing install upgrading from a build before version tracking -> show.
        assertTrue(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 0L,
                currentVersionCode = 32L,
                hasExistingData = true
            )
        )
        // Normal version bump -> show.
        assertTrue(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 31L,
                currentVersionCode = 32L,
                hasExistingData = false
            )
        )
        // Already seen this version -> do not show again.
        assertFalse(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 32L,
                currentVersionCode = 32L,
                hasExistingData = true
            )
        )
    }

    @Test fun `each release resolves notes specific to its own version instead of reusing an older build`() {
        val v202 = ReleaseNotesPolicy.current(versionCode = 31L, versionName = "2.0.2")
        val v203 = ReleaseNotesPolicy.current(versionCode = 32L, versionName = "2.0.3")

        assertEquals(31L, v202.versionCode)
        assertEquals("2.0.2", v202.versionName)
        assertTrue(v202.removed.any { it.contains("lyrics", ignoreCase = true) })

        assertEquals(32L, v203.versionCode)
        assertEquals("2.0.3", v203.versionName)
        assertTrue(v203.added.any { it.contains("local voices", ignoreCase = true) })
        assertNotEquals(v202.added, v203.added)
        assertNotEquals(v202.removed, v203.removed)
    }

    @Test fun `future version uses bundled changelog when not yet in curated catalog`() {
        val bundled = """
            Added:
            - Offline trail sharing via QR code.
            Changed:
            - Faster map tile loading on cold start.
            Removed:
            - Legacy debug overlay.
        """.trimIndent()

        val entry = ReleaseNotesPolicy.current(
            versionCode = 35L,
            versionName = "2.1.0",
            bundledChangelog = bundled
        )
        assertEquals(35L, entry.versionCode)
        assertEquals("2.1.0", entry.versionName)
        assertEquals(listOf("Offline trail sharing via QR code."), entry.added)
        assertEquals(listOf("Faster map tile loading on cold start."), entry.changed)
        assertEquals(listOf("Legacy debug overlay."), entry.removed)
    }

    @Test fun `unknown future version with placeholder changelog falls back cleanly instead of recycling old features`() {
        val entry = ReleaseNotesPolicy.current(
            versionCode = 40L,
            versionName = "2.2.0",
            bundledChangelog = "Soundtrail 2.2.0"
        )
        assertEquals("2.2.0", entry.versionName)
        assertTrue(entry.added.isEmpty())
        assertTrue(entry.removed.isEmpty())
        assertEquals(listOf("Bug fixes and improvements in Soundtrail v2.2.0."), entry.changed)
    }

    @Test fun `history places installed version first and excludes newer unreleased entries`() {
        val history = ReleaseNotesPolicy.history(currentVersionCode = 31L, currentVersionName = "2.0.2")
        assertEquals("2.0.2", history.first().versionName)
        assertTrue(history.size >= 4)
        assertTrue(history.drop(1).all { it.versionCode < 31L })
        assertTrue(history.all { !it.isEmpty })
    }

    @Test fun `parseChangelog ignores bare version placeholder and decodes base64 safely`() {
        assertNull(ReleaseNotesPolicy.parseChangelog(31L, "2.0.2", "Soundtrail 2.0.2"))
        val raw = "Added:\n- New voice options."
        val encoded = Base64.getEncoder().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))
        assertEquals(raw, ReleaseNotesPolicy.decodeBundledChangelog(encoded))
        assertEquals("", ReleaseNotesPolicy.decodeBundledChangelog("%%%not-base64%%%"))
    }
}
