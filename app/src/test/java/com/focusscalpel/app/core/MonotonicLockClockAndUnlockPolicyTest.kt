package com.focusscalpel.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class MonotonicLockClockAndUnlockPolicyTest {

    private val clock = MonotonicLockClock()

    @Test
    fun `monotonic cooldown counts down purely on elapsed realtime and unlocks`() {
        val start = clock.startCooldown(
            durationMs = 60_000L,
            nowWallMs = 1_000_000L,
            nowElapsedMs = 5_000L,
            currentBootCount = 3
        )
        val mid = clock.tick(start, nowWallMs = 1_030_000L, nowElapsedMs = 35_000L, currentBootCount = 3)
        assertFalse(mid.tamperDetected)
        assertFalse(mid.unlocked)
        assertEquals(30_000L, mid.state.remainingDurationMs)
        assertEquals("00:00:30", clock.formatRemaining(mid.state.remainingDurationMs))

        val end = clock.tick(mid.state, nowWallMs = 1_060_000L, nowElapsedMs = 65_000L, currentBootCount = 3)
        assertTrue(end.unlocked)
        assertFalse(end.state.isCooldownActive)
        assertEquals(0L, end.state.remainingDurationMs)
    }

    @Test
    fun `clock tamper forward jump is rejected without shrinking remaining cooldown`() {
        val start = clock.startCooldown(
            durationMs = 3_600_000L, // 1 hr
            nowWallMs = 1_700_000_000_000L,
            nowElapsedMs = 10_000L,
            currentBootCount = 7
        )
        // Attacker advances wall clock by 2 hours while only 5 seconds elapsed!
        val result = clock.onWallTimeChanged(
            state = start,
            nowWallMs = 1_700_000_000_000L + 7_200_000L,
            nowElapsedMs = 15_000L,
            currentBootCount = 7
        )
        assertTrue(result.tamperDetected)
        assertFalse(result.unlocked)
        assertEquals(1, result.state.tamperEventsCount)
        assertEquals(3_595_000L, result.state.remainingDurationMs)
    }

    @Test
    fun `reboot preserves remaining cooldown duration even if rtc jumped`() {
        val start = clock.startCooldown(
            durationMs = 1_800_000L,
            nowWallMs = 1_700_000_000_000L,
            nowElapsedMs = 500_000L,
            currentBootCount = 10
        )
        val afterReboot = clock.tick(
            state = start,
            nowWallMs = 1_700_086_400_000L, // +24h wall clock jump while powered off
            nowElapsedMs = 20_000L,
            currentBootCount = 11
        )
        assertTrue(afterReboot.rebootDetected)
        assertFalse(afterReboot.unlocked)
        assertEquals(1_800_000L, afterReboot.state.remainingDurationMs)
        assertEquals(11, afterReboot.state.bootCount)
    }

    @Test
    fun `recovery key generation and salted sha256 verification work reliably`() {
        val key = RecoveryKeyManager.generateKey(SecureRandom())
        assertTrue(key.matches(Regex("""^[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$""")))
        val salt = RecoveryKeyManager.generateSaltHex()
        val hash = RecoveryKeyManager.hashKey(key, salt)

        assertTrue(RecoveryKeyManager.verifyKey(key, salt, hash))
        assertTrue(RecoveryKeyManager.verifyKey(key.lowercase().replace("-", ""), salt, hash))
        assertFalse(RecoveryKeyManager.verifyKey("AAAA-BBBB-CCCC-DDDD", salt, hash))
        assertFalse(RecoveryKeyManager.verifyKey(key, "wrong_salt", hash))
    }

    @Test
    fun `weekly window evaluates same day and overnight windows accurately`() {
        val zone = ZoneId.of("UTC")
        val sundayWindow = WeeklyWindow(
            enabled = true,
            dayOfWeek = DayOfWeek.SUNDAY.value,
            startMinuteOfDay = 10 * 60,
            endMinuteOfDay = 10 * 60 + 30
        )
        val inside = ZonedDateTime.of(2026, 12, 27, 10, 15, 0, 0, zone) // Sunday
        val outside = ZonedDateTime.of(2026, 12, 27, 10, 30, 0, 0, zone)
        assertTrue(sundayWindow.isWithinWindow(inside))
        assertFalse(sundayWindow.isWithinWindow(outside))
        assertFalse(sundayWindow.canModify(strictArmed = true, inMaintenance = false))
        assertTrue(sundayWindow.canModify(strictArmed = true, inMaintenance = true))

        val overnight = WeeklyWindow(
            enabled = true,
            dayOfWeek = DayOfWeek.SATURDAY.value,
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 30
        )
        assertTrue(overnight.isWithinWindow(ZonedDateTime.of(2026, 12, 26, 23, 45, 0, 0, zone)))
        assertTrue(overnight.isWithinWindow(ZonedDateTime.of(2026, 12, 27, 0, 15, 0, 0, zone)))
    }

    @Test
    fun `boredom gate regenerates after three mistakes and tracks hold progress`() {
        val initial = TranscriptionState(target = BoredomGateValidator.generateChallenge(64))
        assertEquals(64, initial.target.length)

        val m1 = BoredomGateValidator.submitTranscription(initial, "wrong1")
        assertEquals(1, m1.mistakes)
        assertFalse(m1.solved)

        val m2 = BoredomGateValidator.submitTranscription(m1, m1.target, pasteDetected = true)
        assertEquals(2, m2.mistakes)
        assertFalse(m2.solved)

        val m3 = BoredomGateValidator.submitTranscription(m2, "wrong3")
        assertEquals(0, m3.mistakes)
        assertEquals(1, m3.regeneratedCount)
        assertFalse(m3.solved)

        val ok = BoredomGateValidator.submitTranscription(m3, m3.target)
        assertTrue(ok.solved)

        assertEquals(0.5f, BoredomGateValidator.holdProgress(45_000L), 0.001f)
        assertFalse(BoredomGateValidator.isHoldComplete(89_999L))
        assertTrue(BoredomGateValidator.isHoldComplete(90_000L))
    }

    @Test
    fun `strict mode validation enforces recovery key and at least one safe path`() {
        val empty = UnlockPolicyConfig(
            cooldownEnabled = false,
            weeklyWindow = WeeklyWindow(enabled = false),
            boredomGateEnabled = false
        )
        val fail1 = UnlockPolicyEngine.validateCanArmStrictMode(empty)
        assertFalse(fail1.canArm)
        assertEquals(2, fail1.reasons.size)

        val unconfirmed = UnlockPolicyConfig(
            cooldownEnabled = true,
            recoveryKeyHashHex = "abcd",
            recoveryKeySaltHex = "1234",
            recoveryKeyConfirmed = false
        )
        assertFalse(UnlockPolicyEngine.validateCanArmStrictMode(unconfirmed).canArm)

        val valid = unconfirmed.copy(recoveryKeyConfirmed = true)
        assertTrue(UnlockPolicyEngine.validateCanArmStrictMode(valid).canArm)
    }

    @Test
    fun `event throttle debounces content changes and grants intent grace session`() {
        val tracker = EventThrottleAndIntent(contentDebounceMs = 140L, backCooldownMs = 600L, graceSessionMs = 900_000L)
        assertTrue(tracker.shouldProcessEvent("com.google.android.youtube", isWindowStateChange = false, nowElapsedMs = 1000L))
        assertFalse(tracker.shouldProcessEvent("com.google.android.youtube", isWindowStateChange = false, nowElapsedMs = 1100L))
        assertTrue(tracker.shouldProcessEvent("com.google.android.youtube", isWindowStateChange = true, nowElapsedMs = 1110L))

        assertTrue(tracker.canFireEscapeAction("com.google.android.youtube", 2000L))
        assertFalse(tracker.canFireEscapeAction("com.google.android.youtube", 2400L))
        assertTrue(tracker.canFireEscapeAction("com.google.android.youtube", 2600L))

        val cfg = RuleConfig(intentCheckEnabled = true)
        assertTrue(tracker.shouldShowIntentPrompt("com.google.android.youtube", cfg, 5000L))
        tracker.grantIntentGrace("com.google.android.youtube", 5000L)
        assertFalse(tracker.shouldShowIntentPrompt("com.google.android.youtube", cfg, 5000L + 60_000L))
        assertTrue(tracker.shouldShowIntentPrompt("com.google.android.youtube", cfg, 5000L + 900_001L))
    }
}
