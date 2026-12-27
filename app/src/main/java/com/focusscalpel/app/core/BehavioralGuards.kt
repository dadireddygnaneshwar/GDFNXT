package com.focusscalpel.app.core

/**
 * Tracks behavioral intelligence purely in-memory with zero network traffic:
 * 1. Scroll-velocity doomscroll detection (5+ rapid vertical snaps within 15 s)
 * 2. "1-Reel Limit" origin-aware single-video watch mode (IG DMs + WhatsApp/Telegram/Messages)
 * 3. Friction Gradient (Attempt 1 silent -> 2-3 5s pause -> 4+ 15s pause + lockout prompt)
 * 4. Rage-tap cooldown lock (3 blocks inside 30 s -> 5-min app calm-down lock)
 * 5. Target-keyed verified bottom-nav safe-tab coordinate cache for <10 ms repeat escapes
 */
data class CachedTabBounds(
    val packageName: String,
    val orientationPortrait: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val label: String,
    val targetKind: String = "home"
)

enum class FrictionAction {
    SILENT_REDIRECT,
    PAUSE_5S,
    PAUSE_15S_OFFER_LOCKOUT
}

enum class InstagramSafeTab {
    UNKNOWN,
    DIRECT,
    HOME
}

enum class SingleReelOrigin {
    NONE,
    IN_APP_DM,
    EXTERNAL_MESSAGING
}

enum class SingleReelPhase {
    IDLE,
    ARMED,
    WATCHING_REEL_1
}

enum class SingleReelCheckResult {
    BLOCK,
    ALLOW_REEL_1,
    TRIGGER_REEL_2_LIMIT
}

data class ScrollEventDecision(
    val triggeredSingleReelLimit: Boolean = false,
    val triggeredVelocityDoomscroll: Boolean = false,
    val returnToDm: Boolean = false,
    val reason: String = ""
)

class BehavioralGuards(
    private val velocityWindowMs: Long = 15_000L,
    private val velocitySnapThreshold: Int = 5,
    private val frictionWindowMs: Long = 10 * 60_000L,
    private val rageTapWindowMs: Long = 30_000L,
    private val rageTapThreshold: Int = 3,
    private val rageCooldownMs: Long = 5 * 60_000L,
    private val singleReelSettleGraceMs: Long = DEFAULT_SETTLE_GRACE_MS,
    private val armedTtlMs: Long = DEFAULT_ARMED_TTL_MS,
    private val maxSingleReelMs: Long = DEFAULT_MAX_SINGLE_REEL_MS
) {
    private data class SingleReelSession(
        var phase: SingleReelPhase = SingleReelPhase.IDLE,
        var origin: SingleReelOrigin = SingleReelOrigin.NONE,
        var originPkg: String = "",
        var armedAtMs: Long = 0L,
        var reelEnteredAtMs: Long = 0L,
        var initialPagerIndex: Int? = null,
        var initialReelSignature: String = ""
    )

    private val scrollTimestamps = HashMap<String, ArrayDeque<Long>>()
    private val lastScrollIndex = HashMap<String, Int>()
    private val blockAttempts = HashMap<String, ArrayDeque<Long>>()
    private val rageCooldownUntil = HashMap<String, Long>()
    private val singleReelSessions = HashMap<String, SingleReelSession>()
    private val lastExitedOrigin = HashMap<String, Pair<SingleReelOrigin, Long>>()
    private val tabBoundsCache = HashMap<String, CachedTabBounds>()

    private var lastOriginPackage: String = ""
    private var lastOriginTimeMs: Long = 0L
    private var lastSafeInstagramTab: InstagramSafeTab = InstagramSafeTab.UNKNOWN

    fun recordForegroundApp(pkg: String, nowElapsedMs: Long, isSafeMessagingOrigin: Boolean) {
        if (isSafeMessagingOrigin) {
            lastOriginPackage = pkg
            lastOriginTimeMs = nowElapsedMs
        }
    }

    fun getLastOriginPackage(): String = lastOriginPackage

    fun recordLastSafeInstagramTab(tab: InstagramSafeTab) {
        if (tab != InstagramSafeTab.UNKNOWN) {
            lastSafeInstagramTab = tab
        }
    }

    fun getLastSafeInstagramTab(): InstagramSafeTab = lastSafeInstagramTab

    /**
     * Arms the 1-Reel pass while the user is browsing Instagram DMs (direct_inbox / direct_thread).
     * If they previously watched Reel #1 and backed out to DMs, resets cleanly to ARMED so the
     * next shared Reel can play while tapping the Reels bottom tab remains blocked.
     */
    fun armFromInAppDm(
        targetPkg: String,
        nowElapsedMs: Long,
        singleReelEnabled: Boolean
    ) {
        if (targetPkg in RuleMatcherEngine.INSTAGRAM_PACKAGES) {
            lastSafeInstagramTab = InstagramSafeTab.DIRECT
        }
        if (!singleReelEnabled) {
            clearSingleReel(targetPkg)
            return
        }
        val existing = singleReelSessions[targetPkg]
        if (existing != null &&
            existing.phase == SingleReelPhase.WATCHING_REEL_1 &&
            nowElapsedMs - existing.reelEnteredAtMs < 600L
        ) {
            // Transient DM node still visible during entry transition — keep current watch session.
            return
        }
        singleReelSessions[targetPkg] = SingleReelSession(
            phase = SingleReelPhase.ARMED,
            origin = SingleReelOrigin.IN_APP_DM,
            originPkg = targetPkg,
            armedAtMs = nowElapsedMs
        )
    }

    /** Arms the 1-Reel pass when jumping into IG/YT from WhatsApp, Telegram, Messages, or Messenger. */
    fun grantSingleReelFromSafeOrigin(
        targetPkg: String,
        nowElapsedMs: Long,
        singleReelEnabled: Boolean,
        originPkg: String = lastOriginPackage
    ) {
        if (!singleReelEnabled) {
            clearSingleReel(targetPkg)
            return
        }
        singleReelSessions[targetPkg] = SingleReelSession(
            phase = SingleReelPhase.ARMED,
            origin = SingleReelOrigin.EXTERNAL_MESSAGING,
            originPkg = originPkg,
            armedAtMs = nowElapsedMs
        )
    }

    /**
     * Called when the user is on a non-Reel, non-DM safe screen (e.g., Home / Profile / Watch).
     * Immediately ends any completed Reel #1 watch pass or stale IN_APP_DM arm so the Reels tab
     * cannot be bypassed afterward.
     */
    fun onNonReelNonDmScreen(
        targetPkg: String,
        nowElapsedMs: Long,
        isExplicitSafeTabSelected: Boolean
    ) {
        val session = singleReelSessions[targetPkg] ?: return
        when (session.phase) {
            SingleReelPhase.IDLE -> singleReelSessions.remove(targetPkg)
            SingleReelPhase.WATCHING_REEL_1 -> {
                if (nowElapsedMs - session.reelEnteredAtMs >= 1_200L || isExplicitSafeTabSelected) {
                    clearSingleReel(targetPkg)
                }
            }
            SingleReelPhase.ARMED -> {
                val keepBriefExternalRedirect =
                    session.origin == SingleReelOrigin.EXTERNAL_MESSAGING &&
                        !isExplicitSafeTabSelected &&
                        (nowElapsedMs - session.armedAtMs) in 0..4_000L
                if (!keepBriefExternalRedirect) {
                    clearSingleReel(targetPkg)
                }
            }
        }
    }

    /** Revokes any 1-Reel arm/allowance immediately when the user taps the Reels/Shorts bottom tab. */
    fun onBottomReelsTabTapped(pkg: String) {
        clearSingleReel(pkg)
    }

    fun wasRecentlyInMessagingOrigin(nowElapsedMs: Long, windowMs: Long = 12_000L): Boolean {
        return lastOriginPackage.isNotEmpty() && (nowElapsedMs - lastOriginTimeMs) in 0..windowMs
    }

    /** True if the user currently has a valid ARMED or WATCHING_REEL_1 session (or just exited one). */
    fun isSingleReelAllowanceActive(pkg: String, nowElapsedMs: Long): Boolean {
        val session = singleReelSessions[pkg] ?: return false
        return when (session.phase) {
            SingleReelPhase.IDLE -> false
            SingleReelPhase.ARMED -> {
                if (nowElapsedMs - session.armedAtMs > armedTtlMs) {
                    clearSingleReel(pkg)
                    false
                } else {
                    true
                }
            }
            SingleReelPhase.WATCHING_REEL_1 -> {
                if (nowElapsedMs - session.reelEnteredAtMs > maxSingleReelMs) {
                    clearSingleReel(pkg)
                    false
                } else {
                    true
                }
            }
        }
    }

    fun isSingleReelFromDmContext(pkg: String, nowElapsedMs: Long): Boolean {
        val session = singleReelSessions[pkg]
        if (session != null && session.origin != SingleReelOrigin.NONE) {
            return true
        }
        val exited = lastExitedOrigin[pkg]
        return exited != null && exited.first != SingleReelOrigin.NONE && (nowElapsedMs - exited.second) in 0..10_000L
    }

    /**
     * Core 1-Reel Limit evaluation called whenever the matcher sees a Reels/Shorts viewer.
     * - Blocks immediately if the Reels/Shorts bottom tab itself was selected.
     * - Transitions ARMED -> WATCHING_REEL_1 on entry (fresh pager index & signature).
     * - Detects Reel #2 when the creator/audio signature changes after settle grace.
     */
    fun checkSingleReelEntryOrContinuation(
        pkg: String,
        ruleId: String,
        nowElapsedMs: Long,
        singleReelEnabled: Boolean,
        reelSignature: String = ""
    ): SingleReelCheckResult {
        if (!singleReelEnabled) {
            clearSingleReel(pkg)
            return SingleReelCheckResult.BLOCK
        }
        // Bottom-bar Reels/Shorts tab selection is NEVER a shared DM Reel.
        if (ruleId == "ig_reels_tab" || ruleId == "yt_shorts_tab" || ruleId.endsWith("_tab_tap")) {
            clearSingleReel(pkg)
            return SingleReelCheckResult.BLOCK
        }

        val session = singleReelSessions[pkg] ?: return SingleReelCheckResult.BLOCK
        when (session.phase) {
            SingleReelPhase.IDLE -> {
                singleReelSessions.remove(pkg)
                return SingleReelCheckResult.BLOCK
            }
            SingleReelPhase.ARMED -> {
                if (nowElapsedMs - session.armedAtMs > armedTtlMs) {
                    clearSingleReel(pkg)
                    return SingleReelCheckResult.BLOCK
                }
                session.phase = SingleReelPhase.WATCHING_REEL_1
                session.reelEnteredAtMs = nowElapsedMs
                session.initialPagerIndex = null
                session.initialReelSignature = ""
                return SingleReelCheckResult.ALLOW_REEL_1
            }
            SingleReelPhase.WATCHING_REEL_1 -> {
                val elapsedInReel = nowElapsedMs - session.reelEnteredAtMs
                if (elapsedInReel > maxSingleReelMs) {
                    lastExitedOrigin[pkg] = session.origin to nowElapsedMs
                    clearSingleReel(pkg)
                    return SingleReelCheckResult.BLOCK
                }
                // Wait briefly before locking in Reel #1's creator/audio signature so loading UI settles.
                if (session.initialReelSignature.isEmpty() && elapsedInReel >= 450L && reelSignature.isNotEmpty()) {
                    session.initialReelSignature = reelSignature
                    return SingleReelCheckResult.ALLOW_REEL_1
                }
                // After full settle grace, a same-kind signature change (e.g., creator:alice -> creator:bob) = Reel #2!
                if (elapsedInReel >= singleReelSettleGraceMs &&
                    signaturesIndicateDifferentReel(session.initialReelSignature, reelSignature)
                ) {
                    lastExitedOrigin[pkg] = session.origin to nowElapsedMs
                    clearSingleReel(pkg)
                    return SingleReelCheckResult.TRIGGER_REEL_2_LIMIT
                }
                return SingleReelCheckResult.ALLOW_REEL_1
            }
        }
    }

    fun consumeSingleReelAllowance(pkg: String) {
        singleReelSessions.remove(pkg)
    }

    fun clearSingleReel(pkg: String) {
        singleReelSessions.remove(pkg)
    }

    fun clearVelocityState() {
        scrollTimestamps.clear()
        lastScrollIndex.clear()
    }

    fun resetAll() {
        scrollTimestamps.clear()
        lastScrollIndex.clear()
        blockAttempts.clear()
        rageCooldownUntil.clear()
        singleReelSessions.clear()
        lastExitedOrigin.clear()
        lastOriginPackage = ""
        lastOriginTimeMs = 0L
    }

    /**
     * Evaluates a TYPE_VIEW_SCROLLED event for:
     * - Breaking the "1-Reel Limit" (ONLY while actively watching Reel #1 past settle grace,
     *   ONLY on vertical full-screen pager scrolls — never DM chats or comment sheets!).
     * - Rapid vertical fling-scrolling in discovery apps (Reddit, X, Pinterest, LinkedIn, News).
     */
    fun onScrollEvent(
        pkg: String,
        fromIndex: Int,
        toIndex: Int,
        scrollDeltaY: Int,
        nowElapsedMs: Long,
        velocityGuardEnabled: Boolean,
        monitoredVelocityPackages: Set<String>,
        singleReelEnabled: Boolean = true,
        isFullScreenVerticalPager: Boolean = true,
        scrollDeltaX: Int = 0
    ): ScrollEventDecision {
        // 1. Check "1-Reel Limit" swipe trap ONLY while WATCHING_REEL_1.
        val session = singleReelSessions[pkg]
        if (session != null && session.phase == SingleReelPhase.WATCHING_REEL_1) {
            if (!singleReelEnabled) {
                clearSingleReel(pkg)
            } else if (isFullScreenVerticalPager) {
                val isHorizontal = scrollDeltaX != 0 &&
                    kotlin.math.abs(scrollDeltaX) > kotlin.math.abs(scrollDeltaY)
                if (!isHorizontal) {
                    val elapsedInReel = nowElapsedMs - session.reelEnteredAtMs
                    val idxKey = if (toIndex >= 0) toIndex else fromIndex
                    if (elapsedInReel > maxSingleReelMs) {
                        clearSingleReel(pkg)
                    } else if (elapsedInReel < singleReelSettleGraceMs) {
                        // Record initial pager index during load settle, never false-trigger Reel #1!
                        if (session.initialPagerIndex == null && idxKey >= 0) {
                            session.initialPagerIndex = idxKey
                        }
                    } else {
                        val initial = session.initialPagerIndex
                        val movedToNewIndex = initial != null && idxKey >= 0 && idxKey != initial
                        val largeVerticalSwipe = kotlin.math.abs(scrollDeltaY) >= 400
                        if (initial == null && idxKey >= 0 && !largeVerticalSwipe) {
                            session.initialPagerIndex = idxKey
                        } else if (movedToNewIndex || largeVerticalSwipe) {
                            val hadDmOrigin = session.origin != SingleReelOrigin.NONE
                            lastExitedOrigin[pkg] = session.origin to nowElapsedMs
                            clearSingleReel(pkg)
                            return ScrollEventDecision(
                                triggeredSingleReelLimit = true,
                                returnToDm = hadDmOrigin,
                                reason = "1-Reel limit reached — swipe to next Reel blocked"
                            )
                        }
                    }
                }
            }
        }

        // 2. Check rapid vertical scroll velocity on generic discovery feeds
        if (!velocityGuardEnabled || pkg !in monitoredVelocityPackages) {
            return ScrollEventDecision()
        }

        val prevIdx = lastScrollIndex[pkg]
        val isSignificantMove = (fromIndex >= 0 && prevIdx != null && fromIndex != prevIdx) ||
            kotlin.math.abs(scrollDeltaY) > 300 || (fromIndex >= 0 && prevIdx == null)
        if (fromIndex >= 0) lastScrollIndex[pkg] = fromIndex
        if (!isSignificantMove) return ScrollEventDecision()

        val q = scrollTimestamps.getOrPut(pkg) { ArrayDeque() }
        pruneOlderThan(q, nowElapsedMs - velocityWindowMs)
        q.addLast(nowElapsedMs)

        return if (q.size >= velocitySnapThreshold) {
            q.clear()
            ScrollEventDecision(
                triggeredVelocityDoomscroll = true,
                reason = "Rapid doomscroll velocity detected ($velocitySnapThreshold+ snaps in 15s)"
            )
        } else {
            ScrollEventDecision()
        }
    }

    /** Records a block redirect and returns the escalating FrictionAction for this attempt. */
    fun recordBlockAndEvaluateFriction(
        pkg: String,
        nowElapsedMs: Long,
        frictionGradientEnabled: Boolean
    ): FrictionAction {
        val q = blockAttempts.getOrPut(pkg) { ArrayDeque() }
        pruneOlderThan(q, nowElapsedMs - frictionWindowMs)
        q.addLast(nowElapsedMs)

        // Rage-tap 3x inside 30s -> 5-minute app cooldown
        val recent30s = q.count { nowElapsedMs - it <= rageTapWindowMs }
        if (recent30s >= rageTapThreshold) {
            rageCooldownUntil[pkg] = nowElapsedMs + rageCooldownMs
        }

        if (!frictionGradientEnabled) return FrictionAction.SILENT_REDIRECT
        return when {
            q.size <= 1 -> FrictionAction.SILENT_REDIRECT
            q.size <= 3 -> FrictionAction.PAUSE_5S
            else -> FrictionAction.PAUSE_15S_OFFER_LOCKOUT
        }
    }

    fun getRageCooldownRemainingMs(pkg: String, nowElapsedMs: Long): Long {
        val until = rageCooldownUntil[pkg] ?: return 0L
        val rem = until - nowElapsedMs
        if (rem <= 0L) {
            rageCooldownUntil.remove(pkg)
            return 0L
        }
        return rem
    }

    fun cacheVerifiedTabBounds(bounds: CachedTabBounds) {
        val key = "${bounds.packageName}_${bounds.orientationPortrait}_${bounds.targetKind.lowercase()}"
        tabBoundsCache[key] = bounds
    }

    fun getCachedTabBounds(
        pkg: String,
        orientationPortrait: Boolean,
        targetKind: String = "home"
    ): CachedTabBounds? {
        return tabBoundsCache["${pkg}_${orientationPortrait}_${targetKind.lowercase()}"]
    }

    private fun pruneOlderThan(q: ArrayDeque<Long>, cutoffMs: Long) {
        while (q.isNotEmpty() && q.first() < cutoffMs) {
            q.removeFirst()
        }
    }

    companion object {
        const val DEFAULT_SETTLE_GRACE_MS = 1_500L
        const val DEFAULT_ARMED_TTL_MS = 20_000L
        const val DEFAULT_MAX_SINGLE_REEL_MS = 180_000L

        fun signaturesIndicateDifferentReel(initial: String, current: String): Boolean {
            if (initial.isEmpty() || current.isEmpty()) return false
            val initPrefix = initial.substringBefore(':', "")
            val curPrefix = current.substringBefore(':', "")
            if (initPrefix.isEmpty() || initPrefix != curPrefix) return false
            return initial != current
        }

        val DEFAULT_VELOCITY_PACKAGES: Set<String> = setOf(
            "com.reddit.frontpage",
            "com.twitter.android",
            "com.pinterest",
            "com.linkedin.android",
            "com.google.android.googlequicksearchbox"
        )
        val SAFE_MESSAGING_ORIGINS: Set<String> = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "com.google.android.apps.messaging",
            "com.facebook.orca"
        )
    }
}

