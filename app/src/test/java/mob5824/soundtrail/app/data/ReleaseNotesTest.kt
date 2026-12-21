package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {

    @Test fun `release notes show after an update and stay quiet on fresh installs or same version`() {
        // Fresh install with no prior data -> do not show "after update" dialog.
        assertFalse(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 0L,
                currentVersionCode = 27L,
                hasExistingData = false
            )
        )
        // Existing install upgrading from a build before version tracking -> show.
        assertTrue(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 0L,
                currentVersionCode = 27L,
                hasExistingData = true
            )
        )
        // Normal version bump -> show.
        assertTrue(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 26L,
                currentVersionCode = 27L,
                hasExistingData = false
            )
        )
        // Already seen this version -> do not show again.
        assertFalse(
            ReleaseNotesPolicy.shouldShowAfterUpdate(
                lastSeenVersionCode = 27L,
                currentVersionCode = 27L,
                hasExistingData = true
            )
        )
    }

    @Test fun `current release notes include version number and Added, Changed, and Removed sections`() {
        val entry = ReleaseNotesPolicy.current(versionCode = 27L, versionName = "1.3.1")
        assertEquals(27L, entry.versionCode)
        assertEquals("1.3.1", entry.versionName)
        assertFalse(entry.isEmpty)
        assertTrue(entry.added.isNotEmpty())
        assertTrue(entry.changed.isNotEmpty())
        assertTrue(entry.removed.isNotEmpty())

        val history = ReleaseNotesPolicy.history(currentVersionCode = 27L, currentVersionName = "1.3.1")
        assertTrue("history should include current and prior versions", history.size >= 3)
        assertEquals("1.3.1", history.first().versionName)
        assertTrue(history.all { !it.isEmpty })
    }
}
