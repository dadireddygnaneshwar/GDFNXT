package com.focusscalpel.app.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

data class WeeklyWindow(
    val enabled: Boolean = false,
    val dayOfWeek: Int = DayOfWeek.SUNDAY.value, // 1=Mon .. 7=Sun
    val startMinuteOfDay: Int = 10 * 60, // 10:00
    val endMinuteOfDay: Int = 10 * 60 + 30 // 10:30
) {
    fun isWithinWindow(now: ZonedDateTime): Boolean {
        if (!enabled) return false
        val currentMinute = now.hour * 60 + now.minute
        val currentDay = now.dayOfWeek.value
        return if (startMinuteOfDay <= endMinuteOfDay) {
            currentDay == dayOfWeek && currentMinute in startMinuteOfDay until endMinuteOfDay
        } else {
            // Supports overnight window (e.g. 23:30 - 00:30)
            (currentDay == dayOfWeek && currentMinute >= startMinuteOfDay) ||
                (currentDay == nextDay(dayOfWeek) && currentMinute < endMinuteOfDay)
        }
    }

    fun canModify(strictArmed: Boolean, inMaintenance: Boolean): Boolean {
        return !strictArmed || inMaintenance
    }

    fun formatSummary(): String {
        val dayName = DayOfWeek.of(dayOfWeek.coerceIn(1, 7))
            .getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        return "$dayName ${formatMinute(startMinuteOfDay)}–${formatMinute(endMinuteOfDay)}"
    }

    private fun nextDay(day: Int): Int = if (day >= 7) 1 else day + 1

    private fun formatMinute(min: Int): String {
        val clamped = min.coerceIn(0, 24 * 60 - 1)
        return "%02d:%02d".format(clamped / 60, clamped % 60)
    }
}

enum class BoredomChallengeType {
    HASH_TRANSCRIPTION,
    CONTINUOUS_HOLD
}

data class UnlockPolicyConfig(
    val cooldownEnabled: Boolean = true,
    val cooldownDurationMinutes: Int = 60, // 15, 60, 360, 720, 1440
    val weeklyWindow: WeeklyWindow = WeeklyWindow(),
    val boredomGateEnabled: Boolean = false,
    val boredomChallengeType: BoredomChallengeType = BoredomChallengeType.HASH_TRANSCRIPTION,
    val totpEnabled: Boolean = false,
    val totpSecretBase32: String = "",
    val totpConfirmed: Boolean = false,
    val recoveryKeyHashHex: String = "",
    val recoveryKeySaltHex: String = "",
    val recoveryKeyConfirmed: Boolean = false
)

data class ArmValidationResult(
    val canArm: Boolean,
    val reasons: List<String>
)

data class TranscriptionState(
    val target: String,
    val mistakes: Int = 0,
    val regeneratedCount: Int = 0,
    val solved: Boolean = false
)

object RecoveryKeyManager {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    /** Generates a 16-char offline Master Recovery Key in XXXX-XXXX-XXXX-XXXX format. */
    fun generateKey(random: SecureRandom = secureRandom): String {
        val sb = StringBuilder(19)
        for (group in 0 until 4) {
            if (group > 0) sb.append('-')
            for (i in 0 until 4) {
                sb.append(ALPHABET[random.nextInt(ALPHABET.length)])
            }
        }
        return sb.toString()
    }

    fun generateSaltHex(numBytes: Int = 16, random: SecureRandom = secureRandom): String {
        val bytes = ByteArray(numBytes)
        random.nextBytes(bytes)
        return bytes.toHex()
    }

    fun normalizeKey(raw: String): String {
        return raw.uppercase(Locale.US).filter { it.isLetterOrDigit() }
    }

    /** Computes salted SHA-256 hash hex. Raw recovery keys are NEVER persisted. */
    fun hashKey(rawKey: String, saltHex: String): String {
        val normalized = normalizeKey(rawKey)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltHex.lowercase(Locale.US).toByteArray(Charsets.UTF_8))
        digest.update(':'.code.toByte())
        digest.update(normalized.toByteArray(Charsets.UTF_8))
        return digest.digest().toHex()
    }

    /** Constant-time verification of a candidate Master Recovery Key against stored salted SHA-256 hash. */
    fun verifyKey(candidateRaw: String, saltHex: String, storedHashHex: String): Boolean {
        if (saltHex.isBlank() || storedHashHex.isBlank()) return false
        val normalized = normalizeKey(candidateRaw)
        if (normalized.length != 16) return false
        val computed = hashKey(normalized, saltHex)
        return MessageDigest.isEqual(
            computed.lowercase(Locale.US).toByteArray(Charsets.UTF_8),
            storedHashHex.lowercase(Locale.US).toByteArray(Charsets.UTF_8)
        )
    }

    private fun ByteArray.toHex(): String {
        val hex = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }
}

object BoredomGateValidator {
    const val HASH_LENGTH = 64
    const val MAX_MISTAKES_BEFORE_REGEN = 3
    const val REQUIRED_HOLD_MS = 90_000L
    private const val CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz0123456789"
    private val secureRandom = SecureRandom()

    fun generateChallenge(
        length: Int = HASH_LENGTH,
        random: SecureRandom = secureRandom
    ): String {
        val sb = StringBuilder(length)
        for (i in 0 until length) {
            sb.append(CHARS[random.nextInt(CHARS.length)])
        }
        return sb.toString()
    }

    /**
     * Validates a submission attempt for Challenge A (Hash Transcription).
     * Exact case-sensitive match unlocks; 3 mistakes regenerates a fresh challenge.
     */
    fun submitTranscription(
        state: TranscriptionState,
        attempt: String,
        pasteDetected: Boolean = false,
        random: SecureRandom = secureRandom
    ): TranscriptionState {
        if (pasteDetected) {
            val nextMistakes = state.mistakes + 1
            return if (nextMistakes >= MAX_MISTAKES_BEFORE_REGEN) {
                state.copy(
                    target = generateChallenge(state.target.length, random),
                    mistakes = 0,
                    regeneratedCount = state.regeneratedCount + 1,
                    solved = false
                )
            } else {
                state.copy(mistakes = nextMistakes, solved = false)
            }
        }
        if (attempt == state.target) {
            return state.copy(solved = true)
        }
        val nextMistakes = state.mistakes + 1
        return if (nextMistakes >= MAX_MISTAKES_BEFORE_REGEN) {
            state.copy(
                target = generateChallenge(state.target.length, random),
                mistakes = 0,
                regeneratedCount = state.regeneratedCount + 1,
                solved = false
            )
        } else {
            state.copy(mistakes = nextMistakes, solved = false)
        }
    }

    /** Returns normalized [0f..1f] progress for the 90-second unbroken hold challenge. */
    fun holdProgress(heldMs: Long): Float {
        return (heldMs.toFloat() / REQUIRED_HOLD_MS.toFloat()).coerceIn(0f, 1f)
    }

    fun isHoldComplete(heldMs: Long): Boolean = heldMs >= REQUIRED_HOLD_MS
}

object UnlockPolicyEngine {
    const val DEFAULT_MAINTENANCE_DURATION_MS = 15 * 60_000L
    val ALLOWED_COOLDOWN_MINUTES = listOf(15, 60, 360, 720, 1440)

    /** Ensures Strict Mode cannot be armed without a confirmed recovery key and at least one safe unlock path. */
    fun validateCanArmStrictMode(policy: UnlockPolicyConfig): ArmValidationResult {
        val reasons = mutableListOf<String>()
        val hasPath = policy.cooldownEnabled ||
            policy.weeklyWindow.enabled ||
            policy.boredomGateEnabled ||
            (policy.totpEnabled && policy.totpSecretBase32.isNotBlank() && policy.totpConfirmed)
        if (!hasPath) {
            reasons.add("Enable at least one Safe Unlock condition (Cooldown, Weekly Window, Boredom Gate, or TOTP).")
        }
        if (policy.recoveryKeyHashHex.isBlank() || policy.recoveryKeySaltHex.isBlank()) {
            reasons.add("Generate an offline Master Recovery Key before arming.")
        } else if (!policy.recoveryKeyConfirmed) {
            reasons.add("Confirm that you saved your Master Recovery Key offline.")
        }
        return ArmValidationResult(canArm = reasons.isEmpty(), reasons = reasons)
    }

    fun isMaintenanceActive(
        maintenanceUntilElapsedMs: Long,
        nowElapsedMs: Long,
        weeklyWindow: WeeklyWindow,
        nowZoned: ZonedDateTime
    ): Boolean {
        val timerMaintenance = maintenanceUntilElapsedMs > 0L && nowElapsedMs < maintenanceUntilElapsedMs
        return timerMaintenance || weeklyWindow.isWithinWindow(nowZoned)
    }
}
