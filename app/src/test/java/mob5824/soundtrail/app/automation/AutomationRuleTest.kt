package mob5824.soundtrail.app.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import mob5824.soundtrail.app.data.GeoPoint

class MotionClassifierTest {
    @Test fun `classifies speed bands`() {
        assertEquals(MotionKind.STATIONARY, MotionClassifier.classify(0.0f))
        assertEquals(MotionKind.STATIONARY, MotionClassifier.classify(0.4f))
        assertEquals(MotionKind.WALKING, MotionClassifier.classify(0.5f))
        assertEquals(MotionKind.WALKING, MotionClassifier.classify(1.4f))
        assertEquals(MotionKind.RUNNING, MotionClassifier.classify(2.6f))
        assertEquals(MotionKind.RUNNING, MotionClassifier.classify(5.0f))
        assertEquals(MotionKind.DRIVING, MotionClassifier.classify(7.5f))
        assertEquals(MotionKind.DRIVING, MotionClassifier.classify(31.0f))
    }

    @Test fun `absent or invalid speed reads as stationary`() {
        assertEquals(MotionKind.STATIONARY, MotionClassifier.classify(Float.NaN))
        assertEquals(MotionKind.STATIONARY, MotionClassifier.classify(Float.POSITIVE_INFINITY))
        assertEquals(MotionKind.STATIONARY, MotionClassifier.classify(-1f))
    }
}

class AutomationRuleTest {
    private val place = GeoPoint(51.5, -0.1)
    private val rule = AutomationRule(
        id = "r1", name = "Café mix", playlistId = "p1",
        place = place, radiusMeters = 150.0,
        fromMinute = 9 * 60, toMinute = 11 * 60,
        cooldownMinutes = 15L
    )
    private val near = TriggerContext(MotionKind.STATIONARY, GeoPoint(51.5005, -0.1), 10 * 60)

    @Test fun `all set conditions must hold`() {
        assertTrue(rule.satisfiedBy(near))
        assertFalse(rule.satisfiedBy(near.copy(minuteOfDay = 12 * 60)))
        assertFalse(rule.satisfiedBy(near.copy(location = GeoPoint(52.0, -0.1))))
        assertFalse(rule.satisfiedBy(near.copy(location = null)))
    }

    @Test fun `time windows wrap midnight inclusively`() {
        assertTrue(AutomationRule.timeWindowContains(22 * 60, 22 * 60, 2 * 60))
        assertTrue(AutomationRule.timeWindowContains(23 * 60 + 50, 22 * 60, 2 * 60))
        assertTrue(AutomationRule.timeWindowContains(0, 22 * 60, 2 * 60))
        assertTrue(AutomationRule.timeWindowContains(2 * 60, 22 * 60, 2 * 60))
        assertFalse(AutomationRule.timeWindowContains(2 * 60 + 1, 22 * 60, 2 * 60))
        assertTrue(AutomationRule.timeWindowContains(10 * 60, 9 * 60, 11 * 60))
        assertFalse(AutomationRule.timeWindowContains(11 * 60 + 1, 9 * 60, 11 * 60))
        assertFalse(AutomationRule.timeWindowContains(600, -1, 20))
        assertFalse(AutomationRule.timeWindowContains(1440, 0, 1439))
    }

    @Test fun `activity rule matches the same motion only`() {
        val running = AutomationRule("r2", "Run set", "p1", activity = MotionKind.RUNNING)
        assertTrue(running.satisfiedBy(TriggerContext(MotionKind.RUNNING, null, 600)))
        assertFalse(running.satisfiedBy(TriggerContext(MotionKind.DRIVING, null, 600)))
        assertFalse(running.satisfiedBy(TriggerContext(MotionKind.STATIONARY, null, 600)))
    }

    @Test fun `disabled and condition-less rules never fire`() {
        assertFalse(rule.copy(enabled = false).satisfiedBy(near))
        val empty = AutomationRule("r3", "Empty", "p1")
        assertFalse(empty.satisfiedBy(near))
    }

    @Test fun `engine fires once then waits out the cooldown`() {
        val fired = mutableMapOf("r1" to 1_000_000L)
        val context = TriggerContext(MotionKind.STATIONARY, GeoPoint(51.5005, -0.1), 600)
        fun due(nowMs: Long) = AutomationEngine.due(listOf(rule), context, nowMs) { fired[it] }

        val cooldownMs = rule.cooldownMinutes * 60_000L
        assertTrue(due(1_000_000L + cooldownMs - 1).isEmpty())
        // Exactly one cooldown later, and any time after, the rule is due again.
        assertEquals(listOf(rule), due(1_000_000L + cooldownMs))
        assertEquals(listOf(rule), due(1_000_000L + cooldownMs + 1))
        // A rule that has never fired is due immediately.
        assertTrue(AutomationEngine.due(listOf(rule), context, 0L) { null }.isNotEmpty())
    }

    @Test fun `global timeRulesOnlyAtHome restricts time-based triggers to Home without blocking motion rules`() {
        val home = HomePlace(point = place, label = "Apartment", radiusMeters = 150.0)
        val morningRule = AutomationRule(
            id = "r-morning",
            name = "Morning coffee",
            playlistId = "p1",
            fromMinute = 7 * 60,
            toMinute = 9 * 60
        )
        val runningRule = AutomationRule(
            id = "r-run",
            name = "Outdoor run",
            playlistId = "p1",
            activity = MotionKind.RUNNING
        )
        val officeSpot = GeoPoint(51.6000, -0.1000)
        val officeTimeRule = AutomationRule(
            id = "r-office",
            name = "Desk focus",
            playlistId = "p1",
            place = officeSpot,
            radiusMeters = 150.0,
            fromMinute = 9 * 60,
            toMinute = 11 * 60
        )

        val atHomeMorning = TriggerContext(
            motion = MotionKind.STATIONARY,
            location = GeoPoint(51.5004, -0.1),
            minuteOfDay = 8 * 60,
            home = home,
            timeRulesOnlyAtHome = true
        )
        val awayMorning = atHomeMorning.copy(location = officeSpot)
        val noFixMorning = atHomeMorning.copy(location = null)

        assertTrue(morningRule.satisfiedBy(atHomeMorning))
        assertFalse("Time-based rule must not fire away from Home", morningRule.satisfiedBy(awayMorning))
        assertFalse("Time-based rule must not fire without a location fix when restricted to Home", morningRule.satisfiedBy(noFixMorning))
        assertFalse("Time-based rule fails closed if Home is missing while switch is on", morningRule.satisfiedBy(atHomeMorning.copy(home = null)))

        // Non-time motion rules still fire outdoors while away from Home.
        assertTrue(runningRule.satisfiedBy(awayMorning.copy(motion = MotionKind.RUNNING)))

        // A rule explicitly pinned to a different custom place still checks its own place.
        assertTrue(officeTimeRule.satisfiedBy(awayMorning.copy(minuteOfDay = 9 * 60 + 30)))
    }

    @Test fun `per-rule onlyAtHome requires being within Home even when global time switch is off`() {
        val home = HomePlace(point = place, label = "Home", radiusMeters = 120.0)
        val eveningAtHome = AutomationRule(
            id = "r-evening",
            name = "Evening wind-down",
            playlistId = "p1",
            onlyAtHome = true,
            fromMinute = 21 * 60,
            toMinute = 23 * 60
        )
        val arriveHomeOnly = AutomationRule(
            id = "r-home",
            name = "Back home",
            playlistId = "p1",
            onlyAtHome = true
        )
        assertTrue(arriveHomeOnly.hasCondition)

        val insideHome = TriggerContext(
            motion = MotionKind.STATIONARY,
            location = GeoPoint(51.5003, -0.1),
            minuteOfDay = 22 * 60,
            home = home,
            timeRulesOnlyAtHome = false
        )
        val outsideHome = insideHome.copy(location = GeoPoint(51.5100, -0.1))

        assertTrue(eveningAtHome.satisfiedBy(insideHome))
        assertFalse(eveningAtHome.satisfiedBy(outsideHome))
        assertFalse(eveningAtHome.satisfiedBy(insideHome.copy(home = null)))
        assertTrue(arriveHomeOnly.satisfiedBy(insideHome.copy(minuteOfDay = 14 * 60)))
        assertFalse(arriveHomeOnly.satisfiedBy(outsideHome))
    }

    @Test fun `day-of-week filter restricts Home schedules to matching days`() {
        val home = HomePlace(point = place, label = "Home", radiusMeters = 150.0)
        val weekdayMorning = AutomationRule(
            id = "r-weekdays",
            name = "Weekday Morning",
            playlistId = "p-morning",
            onlyAtHome = true,
            fromMinute = 6 * 60,
            toMinute = 10 * 60,
            daysOfWeek = AutomationRule.WEEKDAYS,
            autoPlay = true,
            oncePerWindow = true
        )
        val sundayMorning = AutomationRule(
            id = "r-sunday",
            name = "Sunday Worship",
            playlistId = "p-worship",
            onlyAtHome = true,
            fromMinute = 7 * 60,
            toMinute = 11 * 60,
            daysOfWeek = setOf(7),
            autoPlay = true,
            oncePerWindow = true
        )

        val mondayAt8 = TriggerContext(
            motion = MotionKind.STATIONARY,
            location = GeoPoint(51.5002, -0.1),
            minuteOfDay = 8 * 60,
            home = home,
            dayOfWeek = 1
        )
        val sundayAt8 = mondayAt8.copy(dayOfWeek = 7)

        assertTrue(weekdayMorning.satisfiedBy(mondayAt8))
        assertFalse(sundayMorning.satisfiedBy(mondayAt8))
        assertFalse(weekdayMorning.satisfiedBy(sundayAt8))
        assertTrue(sundayMorning.satisfiedBy(sundayAt8))
    }

    @Test fun `oncePerWindow fires only once during an active time window and resets next day`() {
        val home = HomePlace(point = place, label = "Home", radiusMeters = 150.0)
        val morning = AutomationRule(
            id = "r-once",
            name = "Morning",
            playlistId = "p1",
            onlyAtHome = true,
            fromMinute = 7 * 60,
            toMinute = 9 * 60,
            oncePerWindow = true
        )
        val ctx = TriggerContext(
            motion = MotionKind.STATIONARY,
            location = GeoPoint(51.5002, -0.1),
            minuteOfDay = 7 * 60 + 30,
            home = home,
            dayOfWeek = 2
        )
        val firstFireMs = 1_000_000_000L
        // 30 minutes later (still inside 7:00-9:00 window) -> must not re-fire
        assertTrue(
            AutomationEngine.due(listOf(morning), ctx, firstFireMs + 30 * 60_000L) { firstFireMs }.isEmpty()
        )
        // Next morning (24 hours later) -> due again
        assertEquals(
            listOf(morning),
            AutomationEngine.due(listOf(morning), ctx, firstFireMs + 24 * 60 * 60_000L) { firstFireMs }
        )
    }

    @Test fun `formatTime12h and formatDays produce clean human-readable labels`() {
        assertEquals("12:00 AM", AutomationRule.formatTime12h(0))
        assertEquals("7:30 AM", AutomationRule.formatTime12h(7 * 60 + 30))
        assertEquals("12:00 PM", AutomationRule.formatTime12h(12 * 60))
        assertEquals("9:15 PM", AutomationRule.formatTime12h(21 * 60 + 15))
        assertEquals("Every day", AutomationRule.formatDays(emptySet()))
        assertEquals("Weekdays", AutomationRule.formatDays(AutomationRule.WEEKDAYS))
        assertEquals("Weekends", AutomationRule.formatDays(AutomationRule.WEEKENDS))
        assertEquals("Mon, Wed, Fri", AutomationRule.formatDays(setOf(1, 3, 5)))
    }
}
