package com.prismwall.app.domain.engine

import com.prismwall.app.data.local.RuleEntity
import com.prismwall.app.domain.model.DayMask
import com.prismwall.app.domain.model.EvaluationContext
import com.prismwall.app.domain.model.RuleType
import com.prismwall.app.domain.model.ScreenPosture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEvaluatorTest {

    @Test
    fun timeRule_daytimeRange_matchesInsideAndRejectsOutside() {
        val rule = RuleEntity(
            id = 1,
            name = "Work Hours",
            type = RuleType.TIME,
            targetAlbumId = 10,
            daysOfWeekMask = DayMask.WEEKDAYS,
            startMinuteOfDay = 9 * 60,
            endMinuteOfDay = 17 * 60
        )

        val wedMidday = EvaluationContext(dayOfWeekBit = DayMask.WED, minuteOfDay = 12 * 60)
        val wedEvening = EvaluationContext(dayOfWeekBit = DayMask.WED, minuteOfDay = 19 * 60)
        val satMidday = EvaluationContext(dayOfWeekBit = DayMask.SAT, minuteOfDay = 12 * 60)

        assertTrue(RuleEvaluator.matches(rule, wedMidday))
        assertFalse(RuleEvaluator.matches(rule, wedEvening))
        assertFalse(RuleEvaluator.matches(rule, satMidday))
    }

    @Test
    fun timeRule_overnightRange_handlesMidnightWrap() {
        val nightRule = RuleEntity(
            id = 2,
            name = "Night",
            type = RuleType.TIME,
            targetAlbumId = 20,
            daysOfWeekMask = DayMask.EVERYDAY,
            startMinuteOfDay = 22 * 60,
            endMinuteOfDay = 6 * 60
        )

        assertTrue(RuleEvaluator.matches(nightRule, EvaluationContext(dayOfWeekBit = DayMask.MON, minuteOfDay = 23 * 60 + 30)))
        assertTrue(RuleEvaluator.matches(nightRule, EvaluationContext(dayOfWeekBit = DayMask.MON, minuteOfDay = 2 * 60)))
        assertFalse(RuleEvaluator.matches(nightRule, EvaluationContext(dayOfWeekBit = DayMask.MON, minuteOfDay = 14 * 60)))
    }

    @Test
    fun locationRule_haversineMatchesWithinRadius() {
        val officeRule = RuleEntity(
            id = 3,
            name = "Office",
            type = RuleType.LOCATION,
            targetAlbumId = 30,
            latitude = 35.6812,
            longitude = 139.7671,
            radiusMeters = 500f
        )

        val nearby = EvaluationContext(
            dayOfWeekBit = DayMask.MON,
            minuteOfDay = 600,
            latitude = 35.6820,
            longitude = 139.7675
        )
        val farAway = EvaluationContext(
            dayOfWeekBit = DayMask.MON,
            minuteOfDay = 600,
            latitude = 35.7100,
            longitude = 139.8100
        )
        val noGps = EvaluationContext(dayOfWeekBit = DayMask.MON, minuteOfDay = 600)

        assertTrue(RuleEvaluator.matches(officeRule, nearby))
        assertFalse(RuleEvaluator.matches(officeRule, farAway))
        assertFalse(RuleEvaluator.matches(officeRule, noGps))
    }

    @Test
    fun postureAndDarkModeRules_respectPriorityAndEnabledState() {
        val lowPriority = RuleEntity(
            id = 1,
            name = "Dark Theme",
            type = RuleType.DARK_MODE,
            targetAlbumId = 10,
            priority = 1,
            darkModeTarget = true
        )
        val highPriorityDisabled = RuleEntity(
            id = 2,
            name = "Disabled",
            type = RuleType.SCREEN_POSTURE,
            targetAlbumId = 20,
            priority = 10,
            isEnabled = false,
            postureTarget = ScreenPosture.EXPANDED_MAIN
        )
        val highPriorityActive = RuleEntity(
            id = 3,
            name = "Unfolded Inner",
            type = RuleType.SCREEN_POSTURE,
            targetAlbumId = 30,
            priority = 5,
            postureTarget = ScreenPosture.EXPANDED_MAIN
        )

        val ctxUnfoldedDark = EvaluationContext(
            dayOfWeekBit = DayMask.MON,
            minuteOfDay = 600,
            posture = ScreenPosture.EXPANDED_MAIN,
            isDarkMode = true
        )
        val ctxCoverLight = EvaluationContext(
            dayOfWeekBit = DayMask.MON,
            minuteOfDay = 600,
            posture = ScreenPosture.COMPACT_COVER,
            isDarkMode = false
        )

        val matched = RuleEvaluator.findMatchingRule(
            listOf(lowPriority, highPriorityDisabled, highPriorityActive),
            ctxUnfoldedDark
        )
        assertEquals(3L, matched?.id)

        val none = RuleEvaluator.findMatchingRule(
            listOf(lowPriority, highPriorityDisabled, highPriorityActive),
            ctxCoverLight
        )
        assertNull(none)
    }
}
