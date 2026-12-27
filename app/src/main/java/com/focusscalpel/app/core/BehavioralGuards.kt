package com.focusscalpel.app.core

/**
 * Tracks behavioral intelligence purely in-memory with zero network traffic:
 * 1. Scroll-velocity doomscroll detection (5+ rapid vertical snaps within 15 s)
 * 2. "1-Reel Limit" single-video watch mode when opened from DMs/WhatsApp/Messages
 * 3. Friction Gradient (Attempt 1 silent -> 2-3 5s pause -> 4+ 15s pause + lockout prompt)
 * 4. Rage-tap cooldown lock (3 blocks inside 30 s -> 5-min app calm-down lock)
 * 5. Verified bottom-nav safe-tab coordinate cache for <10 ms repeat escapes
 */
data class CachedTabBounds(
    val packageName: String,
    val orientationPortrait: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val label: String
)

enum class FrictionAction {
    SILENT_REDIRECT,
    PAUSE_5S,
    PAUSE_15S_OFFER_LOCKOUT
}

data class ScrollEventDecision(
    val triggeredSingleReelLimit: Boolean = false,
    val triggeredVelocityDoomscroll: Boolean = false,
    val reason: String = ""
)

class BehavioralGuards(
    private val velocityWindowMs: Long = 15_000L,
    private val velocitySnapThreshold: Int = 5,
    private val frictionWindowMs: Long = 10 * 60_000L,
    private val rageTapWindowMs: Long = 30_000L,
    private val rageTapThreshold: Int = 3,
    private val rageCooldownMs: Long = 5 * 60_000L
) {
    private val scrollTimestamps = HashMap<String, ArrayDeque<Long>>()
    private val lastScrollIndex = HashMap<String, Int>()
    private val blockAttempts = HashMap<String, ArrayDeque<Long>>()
    private val rageCooldownUntil = HashMap<String, Long>()
    private val singleReelAllowedPkg = HashMap<String, Long>() // pkg -> expiryElapsedMs
    private val singleReelInitialIndex = HashMap<String, Int>()
    private val tabBoundsCache = HashMap<String, CachedTabBounds>()

    // Origin tracking (e.g., user tapped a link inside Direct Messages / WhatsApp / Messages)
    private var lastOriginPackage: String = ""
    private var lastOriginTimeMs: Long = 0L

    fun recordForegroundApp(pkg: String, nowElapsedMs: Long, isSafeMessagingOrigin: Boolean) {
        if (isSafeMessagingOrigin) {
            lastOriginPackage = pkg
            lastOriginTimeMs = nowElapsedMs
        }
    }

    /** Marks the user as having just opened DMs inside Instagram/Facebook so a single shared Reel can play. */
    fun grantSingleReelFromSafeOrigin(
        targetPkg: String,
        nowElapsedMs: Long,
        singleReelEnabled: Boolean,
        ttlMs: Long = 90_000L
    ) {
        if (!singleReelEnabled) return
        singleReelAllowedPkg[targetPkg] = nowElapsedMs + ttlMs
        singleReelInitialIndex.remove(targetPkg)
    }

    fun wasRecentlyInMessagingOrigin(nowElapsedMs: Long, windowMs: Long = 8_000L): Boolean {
        return lastOriginPackage.isNotEmpty() && (nowElapsedMs - lastOriginTimeMs) in 0..windowMs
    }

    fun isSingleReelAllowanceActive(pkg: String, nowElapsedMs: Long): Boolean {
        val until = singleReelAllowedPkg[pkg] ?: return false
        if (nowElapsedMs >= until) {
            singleReelAllowedPkg.remove(pkg)
            singleReelInitialIndex.remove(pkg)
            return false
        }
        return true
    }

    fun consumeSingleReelAllowance(pkg: String) {
        singleReelAllowedPkg.remove(pkg)
        singleReelInitialIndex.remove(pkg)
    }

    /**
     * Evaluates a TYPE_VIEW_SCROLLED event for:
     * - Breaking the "1-Reel Limit" (first swipe to Reel #2 immediately ends the single-reel pass).
     * - Rapid vertical fling-scrolling in discovery apps (Reddit, X, Pinterest, LinkedIn, News).
     */
    fun onScrollEvent(
        pkg: String,
        fromIndex: Int,
        toIndex: Int,
        scrollDeltaY: Int,
        nowElapsedMs: Long,
        velocityGuardEnabled: Boolean,
        monitoredVelocityPackages: Set<String>
    ): ScrollEventDecision {
        // 1. Check "1-Reel Limit" swipe trap
        if (isSingleReelAllowanceActive(pkg, nowElapsedMs)) {
            val idxKey = if (toIndex >= 0) toIndex else fromIndex
            val initial = singleReelInitialIndex[pkg]
            if (initial == null && idxKey >= 0) {
                singleReelInitialIndex[pkg] = idxKey
            } else if ((initial != null && idxKey >= 0 && idxKey != initial) || scrollDeltaY > 450) {
                consumeSingleReelAllowance(pkg)
                return ScrollEventDecision(
                    triggeredSingleReelLimit = true,
                    reason = "1-Reel limit reached — swipe to next Reel blocked"
                )
            }
        }

        // 2. Check rapid vertical scroll velocity on generic discovery feeds
        if (!velocityGuardEnabled || pkg !in monitoredVelocityPackages) {
            return ScrollEventDecision()
        }

        val prevIdx = lastScrollIndex[pkg]
        val isSignificantMove = (fromIndex >= 0 && prevIdx != null && fromIndex != prevIdx) ||
            scrollDeltaY > 300 || (fromIndex >= 0 && prevIdx == null)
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
        tabBoundsCache["${bounds.packageName}_${bounds.orientationPortrait}"] = bounds
    }

    fun getCachedTabBounds(pkg: String, orientationPortrait: Boolean): CachedTabBounds? {
        return tabBoundsCache["${pkg}_$orientationPortrait"]
    }

    private fun pruneOlderThan(q: ArrayDeque<Long>, cutoffMs: Long) {
        while (q.isNotEmpty() && q.first() < cutoffMs) {
            q.removeFirst()
        }
    }

    companion object {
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
