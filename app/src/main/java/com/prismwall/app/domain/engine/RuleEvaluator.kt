package com.prismwall.app.domain.engine

import com.prismwall.app.data.local.RuleEntity
import com.prismwall.app.domain.model.EvaluationContext
import com.prismwall.app.domain.model.RuleType
import java.util.Calendar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object RuleEvaluator {

    /**
     * Evaluates enabled rules in priority order (highest priority first) and returns the first
     * matching rule, or null if no rule matches.
     */
    fun findMatchingRule(
        rules: List<RuleEntity>,
        ctx: EvaluationContext
    ): RuleEntity? {
        return rules
            .asSequence()
            .filter { it.isEnabled }
            .sortedWith(compareByDescending<RuleEntity> { it.priority }.thenBy { it.id })
            .firstOrNull { matches(it, ctx) }
    }

    fun matches(rule: RuleEntity, ctx: EvaluationContext): Boolean {
        if (!rule.isEnabled) return false
        return when (rule.type) {
            RuleType.TIME -> matchesTime(rule, ctx.dayOfWeekBit, ctx.minuteOfDay)
            RuleType.LOCATION -> matchesLocation(rule, ctx.latitude, ctx.longitude)
            RuleType.SCREEN_POSTURE -> rule.postureTarget == ctx.posture
            RuleType.DARK_MODE -> rule.darkModeTarget == ctx.isDarkMode
        }
    }

    fun matchesTime(rule: RuleEntity, dayOfWeekBit: Int, minuteOfDay: Int): Boolean {
        if ((rule.daysOfWeekMask and dayOfWeekBit) == 0) return false
        val start = rule.startMinuteOfDay.coerceIn(0, 1439)
        val end = rule.endMinuteOfDay.coerceIn(0, 1439)
        val now = minuteOfDay.coerceIn(0, 1439)
        return if (start <= end) {
            now in start..end
        } else {
            // Overnight range (e.g., 22:00 to 06:00)
            now >= start || now <= end
        }
    }

    fun matchesLocation(rule: RuleEntity, lat: Double?, lon: Double?): Boolean {
        if (lat == null || lon == null) return false
        val dist = haversineMeters(rule.latitude, rule.longitude, lat, lon)
        return dist <= rule.radiusMeters.toDouble().coerceAtLeast(10.0)
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    fun calendarDayToBit(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.MONDAY -> 1 shl 0
        Calendar.TUESDAY -> 1 shl 1
        Calendar.WEDNESDAY -> 1 shl 2
        Calendar.THURSDAY -> 1 shl 3
        Calendar.FRIDAY -> 1 shl 4
        Calendar.SATURDAY -> 1 shl 5
        Calendar.SUNDAY -> 1 shl 6
        else -> 1 shl 0
    }
}
