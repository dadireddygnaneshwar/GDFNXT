package com.focusscalpel.app.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

enum class FocusProfile(val label: String, val summary: String) {
    BALANCED("Balanced", "Core surgical blocking with normal safe zones"),
    STUDY_DEEP_WORK("Study / Deep Work", "Blocks Reels/Shorts/Explore + 5s Intent Pause + Velocity Guard"),
    EVENING_WIND_DOWN("Evening Wind-Down", "Bedtime shield with optional screen-dimming cue"),
    WEEKEND_RELAXED("Weekend Relaxed", "Gentle silent redirects; Anti-Deletion Armor stays locked")
}

data class FocusScheduleConfig(
    val activeProfile: FocusProfile = FocusProfile.BALANCED,
    val windDownEnabled: Boolean = false,
    val windDownStartMin: Int = 22 * 60 + 30, // 22:30
    val windDownEndMin: Int = 6 * 60 + 30,    // 06:30
    val windDownDimCue: Boolean = true,
    val dailyShortBudgetMinutes: Int = 0, // 0 = zero allowance (strict)
    val avgMinutesSavedPerRedirect: Int = 4
) {
    fun isWindDownNow(now: ZonedDateTime): Boolean {
        if (!windDownEnabled) return false
        val m = now.hour * 60 + now.minute
        return if (windDownStartMin <= windDownEndMin) {
            m in windDownStartMin until windDownEndMin
        } else {
            m >= windDownStartMin || m < windDownEndMin
        }
    }

    fun effectiveProfile(now: ZonedDateTime): FocusProfile {
        if (isWindDownNow(now)) return FocusProfile.EVENING_WIND_DOWN
        return activeProfile
    }
}

data class ImpulseHeatmap(
    /** 7 rows (Mon=0..Sun=6) x 24 columns (hour 0..23). */
    val matrix: Array<IntArray>,
    val maxCellCount: Int,
    val peakDayOfWeek: Int, // 1=Mon..7=Sun
    val peakHour: Int,
    val totalEvents: Int
)

data class AnalyticsSummary(
    val todayBlocked: Int,
    val weekBlocked: Int,
    val totalBlocked: Int,
    val tamperBlocked: Int,
    val minutesSavedTotal: Int,
    val urgeSurvivalStreakDays: Int,
    val heatmap: ImpulseHeatmap,
    val peakSuggestion: String
)

object AnalyticsEngine {

    fun computeHeatmap(timestampsWallMs: List<Long>, zone: ZoneId = ZoneId.systemDefault()): ImpulseHeatmap {
        val matrix = Array(7) { IntArray(24) }
        var maxCount = 0
        var peakDayIdx = 0
        var peakHour = 0

        for (ts in timestampsWallMs) {
            val zdt = Instant.ofEpochMilli(ts).atZone(zone)
            val dayIdx = (zdt.dayOfWeek.value - 1).coerceIn(0, 6)
            val hour = zdt.hour.coerceIn(0, 23)
            val next = ++matrix[dayIdx][hour]
            if (next > maxCount) {
                maxCount = next
                peakDayIdx = dayIdx
                peakHour = hour
            }
        }
        return ImpulseHeatmap(
            matrix = matrix,
            maxCellCount = maxCount,
            peakDayOfWeek = peakDayIdx + 1,
            peakHour = peakHour,
            totalEvents = timestampsWallMs.size
        )
    }

    fun formatPeakSuggestion(heatmap: ImpulseHeatmap): String {
        if (heatmap.totalEvents == 0 || heatmap.maxCellCount == 0) {
            return "Keep using FocusScalpel — impulse spikes will map here locally."
        }
        val hourStart = "%02d:00".format(heatmap.peakHour)
        val hourEnd = "%02d:00".format((heatmap.peakHour + 1) % 24)
        val dayName = DayOfWeek.of(heatmap.peakDayOfWeek).name.lowercase().replaceFirstChar { it.uppercase() }
        return "Peak urge window: $dayName $hourStart–$hourEnd (${heatmap.maxCellCount} redirects). Consider Study Mode or Wind-Down."
    }

    /** Computes consecutive clean days since the last unlock/tamper event (or install date fallback). */
    fun computeUrgeStreakDays(lastBreachEpochDay: Long, todayEpochDay: Long): Int {
        if (lastBreachEpochDay <= 0L) return 0
        return (todayEpochDay - lastBreachEpochDay).coerceAtLeast(0L).toInt()
    }
}

/**
 * Pure-Kotlin offline Screen Fingerprint learner & JSON Rule Pack import/export codec.
 * Works via Android Storage Access Framework (no internet / storage permissions required).
 */
object RulePackCodec {
    const val SCHEMA_VERSION = 1

    /**
     * Extracts a distinguishing custom rule from a captured screen snapshot,
     * rejecting generic framework tokens so learned rules stay surgical.
     */
    fun learnRuleFromNode(
        packageName: String,
        viewId: String,
        textOrDesc: String,
        isSelected: Boolean,
        suggestedLabel: String = ""
    ): CustomBlockRule? {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || !pkg.contains('.')) return null

        val shortId = viewId.substringAfter(":id/", viewId).trim()
        val usableId = if (shortId.length >= 4 && GENERIC_IDS.none { shortId.equals(it, ignoreCase = true) }) {
            shortId
        } else {
            ""
        }
        val usableText = textOrDesc.trim().take(40)
        if (usableId.isEmpty() && usableText.isEmpty()) return null

        val label = suggestedLabel.trim().ifEmpty {
            "Learned: ${pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }}"
        }
        return CustomBlockRule(
            id = "ln_${UUID.randomUUID().toString().take(6)}",
            label = label,
            packageName = pkg,
            viewIdContains = usableId,
            textOrDescContains = if (usableId.isNotEmpty()) "" else usableText,
            requireSelected = isSelected,
            escapeNavTarget = "Home",
            enabled = true
        )
    }

    fun exportRulePackJson(rules: List<CustomBlockRule>, extraYouTubePackages: Set<String>): String {
        val sb = StringBuilder(256)
        sb.append("{\n")
        sb.append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        sb.append("  \"generator\": \"FocusScalpel\",\n")
        sb.append("  \"author\": \"Dadireddy Gnaneshwar Reddy (GD)\",\n")
        sb.append("  \"extraYouTubePackages\": [")
        extraYouTubePackages.forEachIndexed { idx, pkg ->
            if (idx > 0) sb.append(", ")
            sb.append('"').append(escapeJson(pkg)).append('"')
        }
        sb.append("],\n")
        sb.append("  \"customRules\": [")
        rules.forEachIndexed { idx, rule ->
            if (idx > 0) sb.append(',')
            sb.append("\n    {")
            sb.append("\"id\":\"").append(escapeJson(rule.id)).append("\",")
            sb.append("\"label\":\"").append(escapeJson(rule.label)).append("\",")
            sb.append("\"pkg\":\"").append(escapeJson(rule.packageName)).append("\",")
            sb.append("\"viewId\":\"").append(escapeJson(rule.viewIdContains)).append("\",")
            sb.append("\"text\":\"").append(escapeJson(rule.textOrDescContains)).append("\",")
            sb.append("\"selected\":").append(rule.requireSelected).append(',')
            sb.append("\"escape\":\"").append(escapeJson(rule.escapeNavTarget)).append("\",")
            sb.append("\"enabled\":").append(rule.enabled)
            sb.append('}')
        }
        if (rules.isNotEmpty()) sb.append("\n  ")
        sb.append("]\n}")
        return sb.toString()
    }

    data class ImportedRulePack(
        val rules: List<CustomBlockRule>,
        val extraYouTubePackages: Set<String>,
        val schemaVersion: Int
    )

    fun importRulePackJson(rawJson: String): ImportedRulePack? {
        return try {
            val parsed = MiniJsonParser(rawJson).parseValue() as? Map<*, *> ?: return null
            val version = (parsed["schemaVersion"] as? Number)?.toInt() ?: 0
            if (version <= 0 || version > SCHEMA_VERSION + 1) return null

            val extra = LinkedHashSet<String>()
            (parsed["extraYouTubePackages"] as? List<*>)?.forEach { item ->
                val pkg = (item as? String)?.trim().orEmpty()
                if (pkg.contains('.') && pkg.length <= 120) extra.add(pkg)
            }

            val parsedRules = ArrayList<CustomBlockRule>()
            (parsed["customRules"] as? List<*>)?.forEach { item ->
                val obj = item as? Map<*, *> ?: return@forEach
                val pkg = (obj["pkg"] as? String)?.trim().orEmpty()
                val viewId = (obj["viewId"] as? String)?.trim().orEmpty()
                val text = (obj["text"] as? String)?.trim().orEmpty()
                if (!pkg.contains('.') || (viewId.isEmpty() && text.isEmpty())) return@forEach
                parsedRules.add(
                    CustomBlockRule(
                        id = (obj["id"] as? String)?.ifBlank { null } ?: "imp_${UUID.randomUUID().toString().take(6)}",
                        label = ((obj["label"] as? String) ?: pkg).take(60),
                        packageName = pkg.take(120),
                        viewIdContains = viewId.take(80),
                        textOrDescContains = text.take(80),
                        requireSelected = (obj["selected"] as? Boolean) ?: false,
                        escapeNavTarget = ((obj["escape"] as? String) ?: "Home").take(24),
                        enabled = (obj["enabled"] as? Boolean) ?: true
                    )
                )
            }
            ImportedRulePack(parsedRules, extra, version)
        } catch (_: Exception) {
            null
        }
    }

    private fun escapeJson(s: String): String = buildString(s.length + 4) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString()
                skipWs()
                require(peek() == ':') { "Expected ':'" }
                pos++
                map[key] = parseValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Expected ',' or '}'")
                }
            }
            error("Unterminated object")
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Expected ',' or ']'")
                }
            }
            error("Unterminated array")
        }

        private fun parseString(): String {
            require(peek() == '"') { "Expected '\"'" }
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < src.length)
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '-' || src[pos] == '.')) pos++
            val token = src.substring(start, pos)
            return if (token.contains('.')) token.toDouble() else token.toLong()
        }

        private fun expectLiteral(lit: String, value: Any?): Any? {
            require(src.startsWith(lit, pos))
            pos += lit.length
            return value
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'
    }

    private val GENERIC_IDS = setOf("root", "content", "container", "frame", "layout", "icon", "title", "text", "image")
}
