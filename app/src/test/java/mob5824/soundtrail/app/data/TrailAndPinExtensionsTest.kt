package mob5824.soundtrail.app.data

import mob5824.soundtrail.app.automation.AutomationRule
import mob5824.soundtrail.app.playback.PlaybackFadeMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailAndPinExtensionsTest {

    @Test fun `PinIcon fromKey resolves known icons case-insensitively and defaults safely`() {
        assertEquals(PinIcon.CHURCH, PinIcon.fromKey("church"))
        assertEquals(PinIcon.GYM, PinIcon.fromKey(" GYM "))
        assertEquals(PinIcon.DEFAULT, PinIcon.fromKey(null))
        assertEquals(PinIcon.DEFAULT, PinIcon.fromKey("unknown"))
    }

    @Test fun `reversed trail flips pin order and flips between-pins leg directions`() {
        val trail = SoundTrail(
            id = "t1",
            name = "Morning Loop",
            note = "",
            pinIds = listOf("a", "b", "c"),
            createdAt = 1L,
            legs = listOf(
                TrailLeg(fromPinId = "a", toPinId = "b", playlistId = "pl1"),
                TrailLeg(fromPinId = "b", toPinId = "c", playlistId = "pl2")
            )
        )
        val rev = SoundTrailLogic.reversed(trail)
        assertEquals(listOf("c", "b", "a"), rev.pinIds)
        assertEquals("pl2", SoundTrailLogic.legBetween(rev, "c", "b")?.playlistId)
        assertEquals("pl1", SoundTrailLogic.legBetween(rev, "b", "a")?.playlistId)
    }

    @Test fun `per-pin schedule matches by pinId or nearby coordinates but never Home-only rules`() {
        val gym = GeoPoint(40.7500, -73.9900)
        val byPinId = AutomationRule(
            id = "r1",
            name = "Gym mornings",
            playlistId = "pl1",
            place = gym,
            pinId = "pin-gym"
        )
        assertTrue(byPinId.matchesPin("pin-gym", gym))
        assertFalse(byPinId.matchesPin("pin-other", gym))

        val homeRule = AutomationRule(
            id = "r2",
            name = "Home evening",
            playlistId = "pl2",
            place = gym,
            onlyAtHome = true
        )
        assertFalse(homeRule.matchesPin("pin-gym", gym))
    }

    @Test fun `smooth pin and trail handoff fade curves ramp monotonically between 0 and 1`() {
        assertEquals(1f, PlaybackFadeMath.fadeOutGain(0, 10), 0.001f)
        assertEquals(0f, PlaybackFadeMath.fadeOutGain(10, 10), 0.001f)
        assertTrue(PlaybackFadeMath.fadeOutGain(5, 10) in 0.05f..0.95f)

        assertEquals(0f, PlaybackFadeMath.fadeInGain(0, 10), 0.001f)
        assertEquals(1f, PlaybackFadeMath.fadeInGain(10, 10), 0.001f)
        assertTrue(PlaybackFadeMath.fadeInGain(5, 10) in 0.05f..0.95f)
    }
}
