package com.focusscalpel.app.core

import com.focusscalpel.app.util.OemSurvivalGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

class V12FeaturesAndAdminFixTest {

    @Test
    fun `device admin activation screen allowed when admin not active yet but deactivation blocked`() {
        val detector = SettingsTamperDetector()
        val config = TamperGuardConfig()

        val activationScreen = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "FocusScalpel"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Activate this device admin app")
            )
        )
        // Must ALLOW activation when Device Admin is NOT yet granted!
        assertNull(detector.evaluateWindow(activationScreen, config, isDeviceAdminActive = false))
        // Must BLOCK once Device Admin IS active!
        assertNotNull(detector.evaluateWindow(activationScreen, config, isDeviceAdminActive = true))

        val deactivationScreen = UiNodeSnapshot(
            packageName = "com.android.settings",
            children = listOf(
                UiNodeSnapshot(packageName = "com.android.settings", text = "FocusScalpel"),
                UiNodeSnapshot(packageName = "com.android.settings", text = "Deactivate this device admin app")
            )
        )
        assertEquals(
            TamperCategory.DEVICE_ADMIN_SETTINGS,
            detector.evaluateWindow(deactivationScreen, config, isDeviceAdminActive = false)?.category
        )
        assertEquals(
            TamperCategory.DEVICE_ADMIN_SETTINGS,
            detector.evaluateWindow(deactivationScreen, config, isDeviceAdminActive = true)?.category
        )
    }

    @Test
    fun `rfc 6238 totp generates and verifies six digit offline codes with clock drift window`() {
        // RFC 6238 test vector secret ("12345678901234567890" in Base32)
        val secret = TotpEngine.encodeBase32("12345678901234567890".toByteArray(Charsets.US_ASCII))
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", secret)

        val epoch = 1_700_000_000L
        val code = TotpEngine.generateCode(secret, epoch)
        assertEquals(6, code.length)
        assertTrue(TotpEngine.verifyCode(secret, code, epoch))
        // ±30s drift tolerated
        assertTrue(TotpEngine.verifyCode(secret, code, epoch + 30L, windowSteps = 1))
        // ±90s rejected
        assertFalse(TotpEngine.verifyCode(secret, code, epoch + 90L, windowSteps = 1))
        // Wrong code rejected
        assertFalse(TotpEngine.verifyCode(secret, "000000", epoch))

        val uri = TotpEngine.buildOtpAuthUri(secret)
        assertTrue(uri.startsWith("otpauth://totp/FocusScalpel:"))
        assertTrue(uri.contains("secret=$secret"))
    }

    @Test
    fun `weighted scorer returns confidence score and respects keyboard and landscape safe zones`() {
        val engine = RuleMatcherEngine()
        val cfg = RuleConfig()

        val ytHeuristic = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(packageName = "com.google.android.youtube", contentDescription = "Remix"),
                UiNodeSnapshot(packageName = "com.google.android.youtube", contentDescription = "Dislike"),
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    isScrollable = true,
                    boundsLeft = 0, boundsTop = 0, boundsRight = 1080, boundsBottom = 2200
                )
            )
        )
        val blocked = engine.evaluate(ytHeuristic, cfg, screenWidth = 1080, screenHeight = 2400)
        assertNotNull(blocked)
        assertTrue((blocked?.confidenceScore ?: 0) >= 60)
        assertTrue(blocked?.matchedSignals?.isNotEmpty() == true)

        // Keyboard open suppresses heuristic Shorts/Explore match so typing is never interrupted.
        assertNull(engine.evaluate(ytHeuristic, cfg, screenWidth = 1080, screenHeight = 2400, isKeyboardOpen = true))

        // Landscape full-screen video (1920x1080) is treated as long-form media safe zone.
        assertNull(engine.evaluate(ytHeuristic, cfg, screenWidth = 1920, screenHeight = 1080))
    }

    @Test
    fun `multilanguage hindi and spanish labels trigger reels block and safe home escape`() {
        val engine = RuleMatcherEngine()
        val cfg = RuleConfig()
        val hindiReels = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = 1080, boundsBottom = 2400,
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "रील्स",
                    isSelected = true,
                    boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "होम",
                    isSelected = false,
                    boundsLeft = 0, boundsTop = 2220, boundsRight = 216, boundsBottom = 2380
                )
            )
        )
        val decision = engine.evaluate(hindiReels, cfg, screenWidth = 1080, screenHeight = 2400)
        assertNotNull(decision)
        val safeHome = engine.findSafeEscapeTarget(hindiReels.flatten(), decision!!.preferredNavTargets, "Instagram", 1080, 2400)
        assertEquals("होम", safeHome?.contentDescription)
    }

    @Test
    fun `embedded webviews and redirect short urls are blocked`() {
        val engine = RuleMatcherEngine()
        val cfg = RuleConfig()

        assertTrue(engine.isBlockedShortFormUrl("https://youtube.com/redirect?q=https%3A%2F%2Fyoutube.com%2Fshorts%2Fabc"))
        assertTrue(engine.isBlockedShortFormUrl("https://youtube.com/shorts/xyz"))
        assertFalse(engine.isBlockedShortFormUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))

        val telegramWebView = UiNodeSnapshot(
            packageName = "org.telegram.messenger",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "org.telegram.messenger",
                    viewIdResourceName = "org.telegram.messenger:id/toolbar_subtitle",
                    text = "https://www.instagram.com/reel/abc123/"
                )
            )
        )
        val decision = engine.evaluate(telegramWebView, cfg)
        assertNotNull(decision)
        assertEquals("In-App WebView", decision?.platform)
    }

    @Test
    fun `behavioral guards enforce 1-reel limit scroll velocity friction gradient and rage cooldown`() {
        val guards = BehavioralGuards(
            velocityWindowMs = 15_000L,
            velocitySnapThreshold = 5,
            rageTapWindowMs = 30_000L,
            rageTapThreshold = 3,
            rageCooldownMs = 300_000L
        )

        // 1-Reel Limit: ARMED from messaging -> enters WATCHING_REEL_1 -> settle scroll allowed -> swipe after settle blocked
        guards.grantSingleReelFromSafeOrigin("com.instagram.android", 1000L, singleReelEnabled = true)
        assertTrue(guards.isSingleReelAllowanceActive("com.instagram.android", 1500L))
        assertEquals(
            SingleReelCheckResult.ALLOW_REEL_1,
            guards.checkSingleReelEntryOrContinuation("com.instagram.android", "ig_reels_container", 1500L, singleReelEnabled = true)
        )
        assertFalse(
            guards.onScrollEvent("com.instagram.android", 0, 0, 0, 2000L, false, emptySet()).triggeredSingleReelLimit
        )
        assertTrue(
            guards.onScrollEvent("com.instagram.android", 1, 1, 500, 3200L, false, emptySet()).triggeredSingleReelLimit
        )
        assertFalse(guards.isSingleReelAllowanceActive("com.instagram.android", 3300L))

        // Scroll velocity: 5 snaps inside 15s triggers doomscroll warning
        var triggered = false
        for (i in 0 until 5) {
            val res = guards.onScrollEvent(
                pkg = "com.reddit.frontpage",
                fromIndex = i,
                toIndex = i,
                scrollDeltaY = 400,
                nowElapsedMs = 10_000L + (i * 1000L),
                velocityGuardEnabled = true,
                monitoredVelocityPackages = BehavioralGuards.DEFAULT_VELOCITY_PACKAGES
            )
            if (res.triggeredVelocityDoomscroll) triggered = true
        }
        assertTrue(triggered)

        // Friction gradient + rage-tap cooldown
        assertEquals(FrictionAction.SILENT_REDIRECT, guards.recordBlockAndEvaluateFriction("com.instagram.android", 1000L, true))
        assertEquals(FrictionAction.PAUSE_5S, guards.recordBlockAndEvaluateFriction("com.instagram.android", 5000L, true))
        assertEquals(FrictionAction.PAUSE_5S, guards.recordBlockAndEvaluateFriction("com.instagram.android", 9000L, true))
        assertTrue(guards.getRageCooldownRemainingMs("com.instagram.android", 10_000L) > 0L)
        assertEquals(FrictionAction.PAUSE_15S_OFFER_LOCKOUT, guards.recordBlockAndEvaluateFriction("com.instagram.android", 12_000L, true))
    }

    @Test
    fun `analytics heatmap and rule pack codec round-trip accurately`() {
        val ts1 = Instant.parse("2026-12-26T22:15:00Z").toEpochMilli() // Saturday 22:xx UTC
        val ts2 = Instant.parse("2026-12-26T22:40:00Z").toEpochMilli()
        val heatmap = AnalyticsEngine.computeHeatmap(listOf(ts1, ts2), ZoneOffset.UTC)
        assertEquals(2, heatmap.maxCellCount)
        assertEquals(22, heatmap.peakHour)
        assertTrue(AnalyticsEngine.formatPeakSuggestion(heatmap).contains("22:00"))
        assertEquals(5, AnalyticsEngine.computeUrgeStreakDays(100L, 105L))

        val learned = RulePackCodec.learnRuleFromNode(
            packageName = "com.example.videoapp",
            viewId = "com.example.videoapp:id/shorts_feed_container",
            textOrDesc = "Shorts",
            isSelected = true
        )
        assertNotNull(learned)
        assertEquals("shorts_feed_container", learned?.viewIdContains)

        val json = RulePackCodec.exportRulePackJson(listOf(learned!!), setOf("app.revanced.android.youtube"))
        val imported = RulePackCodec.importRulePackJson(json)
        assertNotNull(imported)
        assertEquals(1, imported?.rules?.size)
        assertTrue(imported?.extraYouTubePackages?.contains("app.revanced.android.youtube") == true)

        val schedule = FocusScheduleConfig(windDownEnabled = true, windDownStartMin = 22 * 60 + 30, windDownEndMin = 6 * 60 + 30)
        assertTrue(schedule.isWindDownNow(ZonedDateTime.of(2026, 12, 26, 23, 0, 0, 0, ZoneOffset.UTC)))
        assertFalse(schedule.isWindDownNow(ZonedDateTime.of(2026, 12, 26, 12, 0, 0, 0, ZoneOffset.UTC)))

        val colorOsGuide = OemSurvivalGuide.forManufacturer("realme")
        assertEquals("HIGH", colorOsGuide.riskLevel)
        assertTrue(colorOsGuide.steps.any { it.contains("Quick Freeze") })
    }

    @Test
    fun `totp counts as a valid safe unlock path when confirmed`() {
        val policy = UnlockPolicyConfig(
            cooldownEnabled = false,
            weeklyWindow = WeeklyWindow(enabled = false),
            boredomGateEnabled = false,
            totpEnabled = true,
            totpSecretBase32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
            totpConfirmed = true,
            recoveryKeyHashHex = "abcd",
            recoveryKeySaltHex = "1234",
            recoveryKeyConfirmed = true
        )
        assertTrue(UnlockPolicyEngine.validateCanArmStrictMode(policy).canArm)
        assertFalse(UnlockPolicyEngine.validateCanArmStrictMode(policy.copy(totpConfirmed = false)).canArm)
    }
}
