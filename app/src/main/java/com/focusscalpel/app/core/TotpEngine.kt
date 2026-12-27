package com.focusscalpel.app.core

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin RFC 6238 TOTP (6-digit, 30-second window, HmacSHA1) engine.
 * Enables 100% offline Accountability Partner unlock codes with zero internet
 * permissions and zero third-party libraries.
 */
object TotpEngine {
    const val DIGITS = 6
    const val PERIOD_SECONDS = 30L
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val secureRandom = SecureRandom()

    /** Generates a 160-bit Base32 secret (32 chars, compatible with any authenticator app). */
    fun generateSecretBase32(numBytes: Int = 20, random: SecureRandom = secureRandom): String {
        val bytes = ByteArray(numBytes)
        random.nextBytes(bytes)
        return encodeBase32(bytes)
    }

    fun generateCode(
        secretBase32: String,
        epochSeconds: Long,
        periodSeconds: Long = PERIOD_SECONDS
    ): String {
        val keyBytes = decodeBase32(secretBase32)
        if (keyBytes.isEmpty()) return ""
        val counter = Math.floorDiv(epochSeconds, periodSeconds)
        val counterBytes = ByteBuffer.allocate(8).putLong(counter).array()

        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
        val hash = mac.doFinal(counterBytes)

        val offset = hash[hash.lastIndex].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val otp = binary % 1_000_000
        return otp.toString().padStart(DIGITS, '0')
    }

    /** Verifies a 6-digit TOTP code allowing ±[windowSteps] time-step tolerance (default ±30s). */
    fun verifyCode(
        secretBase32: String,
        candidateCode: String,
        epochSeconds: Long,
        windowSteps: Int = 1,
        periodSeconds: Long = PERIOD_SECONDS
    ): Boolean {
        val clean = candidateCode.filter { it.isDigit() }
        if (clean.length != DIGITS || secretBase32.isBlank()) return false
        for (step in -windowSteps..windowSteps) {
            val expected = generateCode(secretBase32, epochSeconds + (step * periodSeconds), periodSeconds)
            if (constantTimeEquals(clean, expected)) return true
        }
        return false
    }

    /** Standard otpauth:// URI shareable with an accountability partner's authenticator app offline. */
    fun buildOtpAuthUri(secretBase32: String, accountLabel: String = "FocusScalpel-Unlock"): String {
        return "otpauth://totp/FocusScalpel:$accountLabel?secret=$secretBase32&issuer=FocusScalpel&digits=$DIGITS&period=$PERIOD_SECONDS"
    }

    fun formatSecretGrouped(secretBase32: String): String {
        return secretBase32.uppercase().filter { it in BASE32_ALPHABET }.chunked(4).joinToString(" ")
    }

    internal fun encodeBase32(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                val idx = (buffer ushr bitsLeft) and 0x1F
                out.append(BASE32_ALPHABET[idx])
            }
        }
        if (bitsLeft > 0) {
            val idx = (buffer shl (5 - bitsLeft)) and 0x1F
            out.append(BASE32_ALPHABET[idx])
        }
        return out.toString()
    }

    internal fun decodeBase32(raw: String): ByteArray {
        val clean = raw.uppercase().filter { it != ' ' && it != '-' && it != '=' }
        if (clean.isEmpty()) return ByteArray(0)
        val out = ArrayList<Byte>(clean.length * 5 / 8)
        var buffer = 0
        var bitsLeft = 0
        for (ch in clean) {
            val valIdx = BASE32_ALPHABET.indexOf(ch)
            if (valIdx < 0) return ByteArray(0)
            buffer = (buffer shl 5) or valIdx
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.add(((buffer ushr bitsLeft) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }
}
