package com.focusscalpel.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V121FixesTest {

    private val engine = RuleMatcherEngine()

    @Test
    fun `instagram escape routes to Messages even when Home has explicit feed_tab id`() {
        val screenW = 1080
        val screenH = 2400
        val root = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = screenW, boundsBottom = screenH,
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/clips_viewer_view_pager"
                ),
                // Right-edge Send button must NEVER be treated as Direct Messages tab.
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Send",
                    isClickable = true,
                    boundsLeft = 920, boundsTop = 1660, boundsRight = 1060, boundsBottom = 1760
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/feed_tab",
                    contentDescription = "Home",
                    isSelected = false,
                    boundsLeft = 0, boundsTop = 2220, boundsRight = 216, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Reels",
                    isSelected = true,
                    boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
                ),
                // Intentionally obfuscated ID on Messages tab — label MUST still beat feed_tab!
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/x9z_tab_2",
                    contentDescription = "Messages · 2 unread",
                    isSelected = false,
                    boundsLeft = 432, boundsTop = 2220, boundsRight = 648, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Profile picture of pookieland.fx",
                    isClickable = true,
                    boundsLeft = 40, boundsTop = 1920, boundsRight = 160, boundsBottom = 2040
                )
            )
        )

        // Default DIRECT_MESSAGES picks Messages tab even though feed_tab has a known ID.
        val dmDecision = engine.evaluate(root, RuleConfig(), screenWidth = screenW, screenHeight = screenH)
        assertNotNull(dmDecision)
        val dmTarget = engine.findSafeEscapeTarget(root.flatten(), dmDecision!!.preferredNavTargets, "Instagram", screenW, screenH)
        assertEquals("Messages · 2 unread", dmTarget?.contentDescription)

        // HOME preference explicitly picks Home.
        val homeDecision = engine.evaluate(
            root,
            RuleConfig(instagramEscapeTarget = InstagramEscapeTarget.HOME),
            screenWidth = screenW,
            screenHeight = screenH
        )
        val homeTarget = engine.findSafeEscapeTarget(root.flatten(), homeDecision!!.preferredNavTargets, "Instagram", screenW, screenH)
        assertEquals("Home", homeTarget?.contentDescription)

        // SMART_DM_OR_LAST picks Messages when last safe tab was DIRECT, else Home.
        val smartCfg = RuleConfig(instagramEscapeTarget = InstagramEscapeTarget.SMART_DM_OR_LAST)
        val smartFromDm = engine.evaluate(root, smartCfg, screenWidth = screenW, screenHeight = screenH, lastSafeInstagramTab = InstagramSafeTab.DIRECT)
        assertEquals("direct", RuleMatcherEngine.preferredTargetKind(smartFromDm!!.preferredNavTargets))
        assertEquals(EscapeStrategy.CLICK_NAV_THEN_BACK, smartFromDm.escapeStrategy)

        val smartPreferBack = engine.evaluate(root, smartCfg, screenWidth = screenW, screenHeight = screenH, preferDmEscape = true)
        assertEquals(EscapeStrategy.BACK_THEN_NAV, smartPreferBack?.escapeStrategy)

        val smartFromHome = engine.evaluate(root, smartCfg, screenWidth = screenW, screenHeight = screenH, lastSafeInstagramTab = InstagramSafeTab.HOME)
        assertEquals("home", RuleMatcherEngine.preferredTargetKind(smartFromHome!!.preferredNavTargets))
    }

    @Test
    fun `tab bounds cache isolates home and direct rectangles separately`() {
        val guards = BehavioralGuards()
        val homeBounds = CachedTabBounds("com.instagram.android", true, 0, 2220, 216, 2380, "Home", targetKind = "home")
        val directBounds = CachedTabBounds("com.instagram.android", true, 432, 2220, 648, 2380, "Messages", targetKind = "direct")
        guards.cacheVerifiedTabBounds(homeBounds)
        guards.cacheVerifiedTabBounds(directBounds)

        assertEquals(0, guards.getCachedTabBounds("com.instagram.android", true, "home")?.left)
        assertEquals(432, guards.getCachedTabBounds("com.instagram.android", true, "direct")?.left)
        assertNull(guards.getCachedTabBounds("com.instagram.android", true, "subscriptions"))
    }

    @Test
    fun `one reel limit works from in-app ig dms ignores load jitter and dm scroll then blocks reel 2`() {
        val guards = BehavioralGuards()
        val pkg = "com.instagram.android"

        // 1. User is browsing IG Direct Messages thread -> arm pass & verify DM detector
        val dmTree = listOf(
            UiNodeSnapshot(pkg, viewIdResourceName = "$pkg:id/direct_thread"),
            UiNodeSnapshot(pkg, contentDescription = "Messages", isSelected = true, boundsTop = 2220, boundsBottom = 2380)
        )
        assertTrue(engine.isInstagramDirectScreen(dmTree, screenHeight = 2400))
        guards.armFromInAppDm(pkg, nowElapsedMs = 1_000L, singleReelEnabled = true)

        // DM chat scrolling (index 14 -> 15) while ARMED MUST NOT poison or trigger Reel #1!
        assertFalse(
            guards.onScrollEvent(pkg, fromIndex = 14, toIndex = 15, scrollDeltaY = 800, nowElapsedMs = 1_500L, velocityGuardEnabled = false, monitoredVelocityPackages = emptySet()).triggeredSingleReelLimit
        )

        // 2. User taps shared Reel inside DM thread (container viewer, NOT bottom Reels tab).
        assertEquals(
            SingleReelCheckResult.ALLOW_REEL_1,
            guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", nowElapsedMs = 2_000L, singleReelEnabled = true)
        )

        // 3. Initial load scroll & large jitter during 1500ms settle grace MUST NOT kill Reel #1.
        assertFalse(
            guards.onScrollEvent(pkg, fromIndex = 0, toIndex = 0, scrollDeltaY = 600, nowElapsedMs = 2_400L, velocityGuardEnabled = false, monitoredVelocityPackages = emptySet()).triggeredSingleReelLimit
        )
        // Comment sheet / non-full-screen scroll MUST NOT kill Reel #1 even after settle grace.
        assertFalse(
            guards.onScrollEvent(pkg, fromIndex = 0, toIndex = 3, scrollDeltaY = 700, nowElapsedMs = 5_000L, velocityGuardEnabled = false, monitoredVelocityPackages = emptySet(), isFullScreenVerticalPager = false).triggeredSingleReelLimit
        )
        // Horizontal swipe MUST NOT kill Reel #1.
        assertFalse(
            guards.onScrollEvent(pkg, fromIndex = 0, toIndex = 1, scrollDeltaY = 40, nowElapsedMs = 5_200L, velocityGuardEnabled = false, monitoredVelocityPackages = emptySet(), scrollDeltaX = 650).triggeredSingleReelLimit
        )

        // 4. Vertical pager swipe to Reel #2 after settle grace triggers & requests returnToDm = true!
        val swipe2 = guards.onScrollEvent(
            pkg = pkg,
            fromIndex = 0,
            toIndex = 1,
            scrollDeltaY = 550,
            nowElapsedMs = 6_000L,
            velocityGuardEnabled = false,
            monitoredVelocityPackages = emptySet()
        )
        assertTrue(swipe2.triggeredSingleReelLimit)
        assertTrue(swipe2.returnToDm)
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 6_100L))
    }

    @Test
    fun `one reel limit detects reel 2 via creator signature change even without scroll events`() {
        val guards = BehavioralGuards()
        val pkg = "com.instagram.android"

        val reel1Nodes = listOf(
            UiNodeSnapshot(pkg, contentDescription = "Profile picture of alice_creator"),
            UiNodeSnapshot(pkg, viewIdResourceName = "$pkg:id/clips_viewer_view_pager")
        )
        val reel2Nodes = listOf(
            UiNodeSnapshot(pkg, contentDescription = "Profile picture of bob_creator"),
            UiNodeSnapshot(pkg, viewIdResourceName = "$pkg:id/clips_viewer_view_pager")
        )
        val sig1 = engine.extractReelSignature(reel1Nodes)
        val sig2 = engine.extractReelSignature(reel2Nodes)
        assertEquals("creator:alice_creator", sig1)
        assertEquals("creator:bob_creator", sig2)

        guards.armFromInAppDm(pkg, nowElapsedMs = 1_000L, singleReelEnabled = true)
        assertEquals(SingleReelCheckResult.ALLOW_REEL_1, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 2_000L, true, sig1))
        // Capture sig1 after 450ms settle
        assertEquals(SingleReelCheckResult.ALLOW_REEL_1, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 2_600L, true, sig1))
        // Same-creator refresh stays allowed
        assertEquals(SingleReelCheckResult.ALLOW_REEL_1, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 4_000L, true, sig1))
        // Different-kind signature (audio vs creator) does NOT false-trigger
        assertEquals(SingleReelCheckResult.ALLOW_REEL_1, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 4_500L, true, "audio:somesong"))
        // Creator changed -> Reel #2 caught!
        assertEquals(SingleReelCheckResult.TRIGGER_REEL_2_LIMIT, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 5_000L, true, sig2))
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 5_100L))
    }

    @Test
    fun `bottom reels tab tap and navigating home immediately revoke one reel allowance`() {
        val guards = BehavioralGuards()
        val pkg = "com.instagram.android"

        // Right after DMs, tapping/selecting the Reels bottom tab MUST be blocked immediately.
        guards.armFromInAppDm(pkg, nowElapsedMs = 1_000L, singleReelEnabled = true)
        assertEquals(SingleReelCheckResult.BLOCK, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_tab", 1_500L, true))
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 1_600L))

        // After going to Home, stale arm MUST be cleared.
        guards.armFromInAppDm(pkg, nowElapsedMs = 2_000L, singleReelEnabled = true)
        guards.onNonReelNonDmScreen(pkg, nowElapsedMs = 2_500L, isExplicitSafeTabSelected = true)
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 2_600L))

        // Turning off 1-Reel limit immediately clears state and blocks.
        guards.armFromInAppDm(pkg, nowElapsedMs = 3_000L, singleReelEnabled = true)
        assertEquals(SingleReelCheckResult.BLOCK, guards.checkSingleReelEntryOrContinuation(pkg, "ig_reels_container", 3_500L, singleReelEnabled = false))
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 3_600L))

        // resetAll() clears rage cooldowns, velocity, and 1-Reel sessions completely.
        guards.recordBlockAndEvaluateFriction(pkg, 1_000L, true)
        guards.recordBlockAndEvaluateFriction(pkg, 2_000L, true)
        guards.recordBlockAndEvaluateFriction(pkg, 3_000L, true)
        assertTrue(guards.getRageCooldownRemainingMs(pkg, 3_500L) > 0L)
        guards.armFromInAppDm(pkg, nowElapsedMs = 4_000L, singleReelEnabled = true)
        guards.resetAll()
        assertEquals(0L, guards.getRageCooldownRemainingMs(pkg, 4_100L))
        assertFalse(guards.isSingleReelAllowanceActive(pkg, 4_100L))
    }

    @Test
    fun `locale direct matching handles unread suffixes without false matching chat text`() {
        assertTrue(LocaleKeywords.matchesExactOrTab("messages · 2 unread", LocaleKeywords.DIRECT_LABELS))
        assertTrue(LocaleKeywords.matchesExactOrTab("messages 3 new", LocaleKeywords.DIRECT_LABELS))
        assertTrue(LocaleKeywords.matchesExactOrTab("direct messages", LocaleKeywords.DIRECT_LABELS))
        assertFalse(LocaleKeywords.matchesExactOrTab("messages from alice", LocaleKeywords.DIRECT_LABELS))
    }
}
