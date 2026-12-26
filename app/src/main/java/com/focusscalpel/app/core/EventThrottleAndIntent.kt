package com.focusscalpel.app.core

/**
 * Pure-Kotlin helper tracking per-package event debouncing, back-action cooldown locks,
 * and 5-second Intent Check 15-minute grace sessions.
 */
class EventThrottleAndIntent(
    private val contentDebounceMs: Long = 140L,
    private val backCooldownMs: Long = 600L,
    private val graceSessionMs: Long = 15 * 60_000L
) {
    private val lastContentEventMs = HashMap<String, Long>()
    private val lastEscapeActionMs = HashMap<String, Long>()
    private val graceUntilElapsedMs = HashMap<String, Long>()

    /** Returns true if the event should be processed; state changes bypass debounce immediately. */
    fun shouldProcessEvent(
        packageName: String,
        isWindowStateChange: Boolean,
        nowElapsedMs: Long
    ): Boolean {
        if (isWindowStateChange) {
            lastContentEventMs[packageName] = nowElapsedMs
            return true
        }
        val prev = lastContentEventMs[packageName] ?: Long.MIN_VALUE
        if (prev != Long.MIN_VALUE && nowElapsedMs - prev < contentDebounceMs) {
            return false
        }
        lastContentEventMs[packageName] = nowElapsedMs
        return true
    }

    /** Enforces 600 ms cooldown lock on escape actions to prevent app-exit loops. */
    fun canFireEscapeAction(packageName: String, nowElapsedMs: Long): Boolean {
        val prev = lastEscapeActionMs[packageName] ?: Long.MIN_VALUE
        if (prev != Long.MIN_VALUE && nowElapsedMs - prev < backCooldownMs) {
            return false
        }
        lastEscapeActionMs[packageName] = nowElapsedMs
        return true
    }

    fun shouldShowIntentPrompt(
        packageName: String,
        config: RuleConfig,
        nowElapsedMs: Long
    ): Boolean {
        if (!config.intentCheckEnabled) return false
        val monitored = packageName in config.intentCheckPackages ||
            config.extraYouTubePackages.any { it.trim() == packageName }
        if (!monitored) return false
        val graceUntil = graceUntilElapsedMs[packageName] ?: 0L
        return nowElapsedMs >= graceUntil
    }

    fun grantIntentGrace(packageName: String, nowElapsedMs: Long) {
        graceUntilElapsedMs[packageName] = nowElapsedMs + graceSessionMs
    }

    fun clearIntentGrace(packageName: String) {
        graceUntilElapsedMs.remove(packageName)
    }
}
