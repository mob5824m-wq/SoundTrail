package mob5824.soundtrail.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {

    @Test fun `volume stays full until entering the fade window and eases smoothly to zero`() {
        assertEquals(1f, SleepTimerMath.volumeForRemaining(60_000L), 0.0001f)
        assertEquals(1f, SleepTimerMath.volumeForRemaining(15_000L), 0.0001f)

        val halfway = SleepTimerMath.volumeForRemaining(7_500L)
        assertTrue("expected smooth ease-out halfway (0.25), got $halfway", halfway in 0.20f..0.30f)

        val almostDone = SleepTimerMath.volumeForRemaining(1_500L)
        assertTrue("expected quiet tail near zero, got $almostDone", almostDone in 0.005f..0.05f)

        assertEquals(0f, SleepTimerMath.volumeForRemaining(0L), 0.0001f)
        assertEquals(0f, SleepTimerMath.volumeForRemaining(-500L), 0.0001f)
    }

    @Test fun `badge labels and status text describe every timer mode clearly`() {
        assertNull(SleepTimerMath.badgeLabel(SleepTimerState()))
        assertEquals("End", SleepTimerMath.badgeLabel(SleepTimerState(mode = SleepTimerMode.END_OF_TRACK)))
        assertEquals(
            "15m",
            SleepTimerMath.badgeLabel(SleepTimerState(mode = SleepTimerMode.DURATION, remainingMs = 15 * 60_000L))
        )
        assertEquals(
            "0:12",
            SleepTimerMath.badgeLabel(SleepTimerState(mode = SleepTimerMode.DURATION, remainingMs = 12_000L))
        )
        assertTrue(
            SleepTimerMath.statusText(
                SleepTimerState(mode = SleepTimerMode.DURATION, remainingMs = 8_000L, fading = true)
            ).contains("Fading out")
        )
    }
}
