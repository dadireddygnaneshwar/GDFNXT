package com.focusscalpel.app.core

import kotlin.math.abs

/**
 * Persisted monotonic lock-clock state.
 * Tracks BOTH wall-clock target (for display) and monotonic remaining duration
 * decremented strictly via elapsedRealtime() deltas + bootCount checkpoints.
 */
data class LockClockState(
    val isCooldownActive: Boolean = false,
    val lockEndWallTimeMs: Long = 0L,
    val remainingDurationMs: Long = 0L,
    val lastWallTimeMs: Long = 0L,
    val lastElapsedRealtimeMs: Long = 0L,
    val bootCount: Int = -1,
    val tamperEventsCount: Int = 0
)

data class ClockTickResult(
    val state: LockClockState,
    val tamperDetected: Boolean,
    val tamperDeltaMs: Long,
    val rebootDetected: Boolean,
    val unlocked: Boolean
)

/**
 * Anti-clock-tamper monotonic timekeeper.
 * Rejects suspicious wall-clock jumps (> 90s relative to elapsedRealtime delta without reboot).
 */
class MonotonicLockClock(
    private val jumpThresholdMs: Long = CLOCK_JUMP_THRESHOLD_MS
) {
    fun startCooldown(
        durationMs: Long,
        nowWallMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int,
        existingTamperCount: Int = 0
    ): LockClockState {
        val safeDuration = durationMs.coerceAtLeast(1_000L)
        return LockClockState(
            isCooldownActive = true,
            lockEndWallTimeMs = nowWallMs + safeDuration,
            remainingDurationMs = safeDuration,
            lastWallTimeMs = nowWallMs,
            lastElapsedRealtimeMs = nowElapsedMs,
            bootCount = currentBootCount,
            tamperEventsCount = existingTamperCount
        )
    }

    fun cancelCooldown(state: LockClockState): LockClockState {
        return state.copy(
            isCooldownActive = false,
            lockEndWallTimeMs = 0L,
            remainingDurationMs = 0L
        )
    }

    fun tick(
        state: LockClockState,
        nowWallMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): ClockTickResult {
        if (!state.isCooldownActive) {
            return ClockTickResult(
                state = state.copy(
                    lastWallTimeMs = nowWallMs,
                    lastElapsedRealtimeMs = nowElapsedMs,
                    bootCount = currentBootCount
                ),
                tamperDetected = false,
                tamperDeltaMs = 0L,
                rebootDetected = false,
                unlocked = false
            )
        }

        val rebooted = (state.bootCount >= 0 && currentBootCount >= 0 && currentBootCount != state.bootCount) ||
            nowElapsedMs < state.lastElapsedRealtimeMs

        if (rebooted) {
            // Preserve remainingDurationMs across reboot so users cannot skip cooldown by rebooting
            // and shifting the RTC clock while powered off. Re-anchor monotonic baseline cleanly.
            val newState = state.copy(
                lockEndWallTimeMs = nowWallMs + state.remainingDurationMs,
                lastWallTimeMs = nowWallMs,
                lastElapsedRealtimeMs = nowElapsedMs,
                bootCount = currentBootCount
            )
            return ClockTickResult(
                state = newState,
                tamperDetected = false,
                tamperDeltaMs = 0L,
                rebootDetected = true,
                unlocked = false
            )
        }

        val elapsedDelta = (nowElapsedMs - state.lastElapsedRealtimeMs).coerceAtLeast(0L)
        val wallDelta = nowWallMs - state.lastWallTimeMs
        val driftMs = wallDelta - elapsedDelta
        val tamperDetected = abs(driftMs) > jumpThresholdMs

        // ALWAYS decrement strictly using monotonic elapsedRealtime delta, never wall clock.
        val newRemaining = (state.remainingDurationMs - elapsedDelta).coerceAtLeast(0L)
        val unlocked = newRemaining == 0L

        val newState = state.copy(
            isCooldownActive = !unlocked,
            lockEndWallTimeMs = if (unlocked) 0L else nowWallMs + newRemaining,
            remainingDurationMs = newRemaining,
            lastWallTimeMs = nowWallMs,
            lastElapsedRealtimeMs = nowElapsedMs,
            bootCount = currentBootCount,
            tamperEventsCount = if (tamperDetected) state.tamperEventsCount + 1 else state.tamperEventsCount
        )

        return ClockTickResult(
            state = newState,
            tamperDetected = tamperDetected,
            tamperDeltaMs = if (tamperDetected) driftMs else 0L,
            rebootDetected = false,
            unlocked = unlocked
        )
    }

    /** Convenience wrapper invoked by ACTION_TIME_CHANGED / ACTION_TIMEZONE_CHANGED receivers. */
    fun onWallTimeChanged(
        state: LockClockState,
        nowWallMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): ClockTickResult = tick(state, nowWallMs, nowElapsedMs, currentBootCount)

    /** Formats remaining ms as HH:MM:SS for tabular monospace display. */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return "%02d:%02d:%02d".format(hours, minutes, seconds)
    }

    companion object {
        const val CLOCK_JUMP_THRESHOLD_MS = 90_000L
    }
}
