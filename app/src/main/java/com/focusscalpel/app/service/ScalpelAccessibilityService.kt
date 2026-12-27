package com.focusscalpel.app.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.focusscalpel.app.core.BehavioralGuards
import com.focusscalpel.app.core.BlockDecision
import com.focusscalpel.app.core.CachedTabBounds
import com.focusscalpel.app.core.EscapeStrategy
import com.focusscalpel.app.core.EventThrottleAndIntent
import com.focusscalpel.app.core.FocusScheduleConfig
import com.focusscalpel.app.core.FrictionAction
import com.focusscalpel.app.core.InstagramSafeTab
import com.focusscalpel.app.core.LocaleKeywords
import com.focusscalpel.app.core.RuleConfig
import com.focusscalpel.app.core.RuleMatcherEngine
import com.focusscalpel.app.core.SettingsTamperDetector
import com.focusscalpel.app.core.SingleReelCheckResult
import com.focusscalpel.app.core.TamperGuardConfig
import com.focusscalpel.app.core.UiNodeSnapshot
import com.focusscalpel.app.data.AuditEventType
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.data.InspectedNodeSnapshot
import com.focusscalpel.app.overlay.ShieldOverlayManager
import com.focusscalpel.app.util.NotificationHelper
import com.focusscalpel.app.util.ProtectionHelpers
import com.focusscalpel.app.widget.FocusStatusWidgetProvider
import com.focusscalpel.app.worker.ClockHeartbeatWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Surgical anti-doomscroll & anti-tamper AccessibilityService (v1.2.1).
 *
 * Fast-path contract:
 * 1. Immediately return if Master Guard is OFF (unless Inspector is active) or package is unmonitored.
 * 2. Debounce TYPE_WINDOW_CONTENT_CHANGED (140 ms/package); keep STATE_CHANGED & CLICKED instant.
 * 3. BFS traversal guarantees top header & bottom navigation bar survive deep feed trees.
 * 4. Geometry-verified safe tab escape (DM-first / Smart / Home) + cancellable verification ladder.
 */
class ScalpelAccessibilityService : AccessibilityService() {

    private val ruleEngine = RuleMatcherEngine()
    private val tamperDetector = SettingsTamperDetector()
    private val behavioral = BehavioralGuards()
    private val throttle = EventThrottleAndIntent(
        contentDebounceMs = 140L,
        backCooldownMs = 600L,
        graceSessionMs = 15 * 60_000L
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private val escapeGeneration = AtomicInteger(0)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var store: FocusStore
    private lateinit var overlays: ShieldOverlayManager

    @Volatile
    private var guardMasterEnabled = true
    @Volatile
    private var ruleConfig = RuleConfig()
    @Volatile
    private var tamperConfig = TamperGuardConfig()
    @Volatile
    private var scheduleConfig = FocusScheduleConfig()
    @Volatile
    private var watchedPackages: HashSet<String> = HashSet()
    @Volatile
    private var inspectorEnabled = false
    @Volatile
    private var lastForegroundPkg = ""

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_TIME_TICK || intent.action == Intent.ACTION_SCREEN_ON) {
                store.recordServiceHeartbeat()
                val unlocked = store.tickMonotonicClock()
                if (unlocked) {
                    NotificationHelper.postMaintenanceUnlockedNotification(applicationContext)
                }
                if (store.checkAndCompletePomodoro()) {
                    FocusStatusWidgetProvider.updateAll(applicationContext)
                }
                refreshCachedConfig()
            }
        }
    }

    private val packageAddedReceiver = com.focusscalpel.app.receiver.PackageAddedReceiver()

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = FocusStore.get(this)
        overlays = ShieldOverlayManager(this)
        store.recordServiceHeartbeat()
        refreshCachedConfig()

        serviceScope.launch {
            store.revision.collectLatest {
                refreshCachedConfig()
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(timeTickReceiver, filter)

        // Android 8+ restricts manifest-registered ACTION_PACKAGE_ADDED; dynamic registration guarantees delivery.
        val pkgFilter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(packageAddedReceiver, pkgFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(packageAddedReceiver, pkgFilter)
        }

        ClockHeartbeatWorker.schedule(this)
        NotificationHelper.updatePersistentGuardNotification(
            this,
            enabled = store.isPersistentNotificationEnabled(),
            strictArmed = store.isStrictModeArmed(),
            paused = !store.isGuardMasterEnabled()
        )
    }

    override fun onDestroy() {
        escapeGeneration.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(timeTickReceiver) }
        runCatching { unregisterReceiver(packageAddedReceiver) }
        overlays.dismissAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {
        escapeGeneration.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        overlays.dismissAll()
    }

    private fun refreshCachedConfig() {
        val nextMaster = store.isGuardMasterEnabled()
        val nextRule = store.loadRuleConfig()
        val nextTamper = store.loadTamperGuardConfig()
        val nextSchedule = store.loadFocusSchedule()
        val tamperArmed = store.isTamperGuardCurrentlyEnforced()
        val nextInspector = store.isLiveNodeInspectorEnabled()

        val prevMaster = guardMasterEnabled
        guardMasterEnabled = nextMaster
        ruleConfig = nextRule
        tamperConfig = nextTamper
        scheduleConfig = nextSchedule
        inspectorEnabled = nextInspector

        if (!nextMaster) {
            watchedPackages = HashSet()
            escapeGeneration.incrementAndGet()
            mainHandler.removeCallbacksAndMessages(null)
            behavioral.resetAll()
            store.clearTemporaryLockout()
            overlays.dismissBlockingOverlays()
        } else {
            watchedPackages = ruleEngine.buildWatchedPackages(nextRule, tamperArmed)
            if (!nextRule.singleReelLimitEnabled || !nextRule.blockInstagramReels) {
                RuleMatcherEngine.INSTAGRAM_PACKAGES.forEach { behavioral.clearSingleReel(it) }
            }
            if (!nextRule.singleReelLimitEnabled || !nextRule.blockYouTubeShorts) {
                (RuleMatcherEngine.YOUTUBE_PACKAGES + nextRule.extraYouTubePackages).forEach {
                    behavioral.clearSingleReel(it)
                }
            }
            if (!nextRule.blockInstagramReels && !nextRule.blockYouTubeShorts) {
                store.clearTemporaryLockout()
                escapeGeneration.incrementAndGet()
                mainHandler.removeCallbacksAndMessages(null)
            }
            if (!nextRule.velocityGuardEnabled) {
                behavioral.clearVelocityState()
            }
            if (!nextRule.intentCheckEnabled) {
                overlays.dismissIntentOverlay()
            }
            if (!prevMaster) {
                lastForegroundPkg = ""
            }
        }

        if (!nextInspector) {
            overlays.updateInspectorPill(enabled = false, node = null)
        }
        val showWindDownDim = nextMaster && nextSchedule.windDownDimCue && nextSchedule.isWindDownNow(ZonedDateTime.now())
        overlays.updateWindDownDimCue(showWindDownDim)

        NotificationHelper.updatePersistentGuardNotification(
            this,
            enabled = store.isPersistentNotificationEnabled(),
            strictArmed = store.isStrictModeArmed(),
            paused = !nextMaster
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString() ?: return

        // FAST-PATH LINE 1: Return immediately when Master Guard is OFF or package is unmonitored.
        if (!guardMasterEnabled && !inspectorEnabled) return
        if (pkg !in watchedPackages && !inspectorEnabled) return
        if (pkg == packageName) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val isStateChange = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val isClick = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val isScroll = ev.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED

        if (inspectorEnabled) {
            captureNodeForInspector(ev, pkg)
        }

        if (!guardMasterEnabled || pkg !in watchedPackages) return

        val configSnapshot = ruleConfig

        // Track messaging origins for "1-Reel Limit" single-watch allowance
        if (isStateChange && pkg != lastForegroundPkg) {
            val prevPkg = lastForegroundPkg
            lastForegroundPkg = pkg
            if (pkg in BehavioralGuards.SAFE_MESSAGING_ORIGINS) {
                behavioral.recordForegroundApp(pkg, nowElapsed, isSafeMessagingOrigin = true)
            } else if (isReelBlockEnabledForPkg(pkg, configSnapshot) &&
                (prevPkg in BehavioralGuards.SAFE_MESSAGING_ORIGINS || behavioral.wasRecentlyInMessagingOrigin(nowElapsed))
            ) {
                behavioral.grantSingleReelFromSafeOrigin(
                    targetPkg = pkg,
                    nowElapsedMs = nowElapsed,
                    singleReelEnabled = configSnapshot.singleReelLimitEnabled,
                    originPkg = if (prevPkg in BehavioralGuards.SAFE_MESSAGING_ORIGINS) prevPkg else behavioral.getLastOriginPackage()
                )
            }

            // Enforce active 30-min extra Focus Lockout ONLY while blocking is enabled for that app.
            val lockoutRem = store.getTemporaryLockoutRemainingMs()
            if (lockoutRem > 0L && isReelBlockEnabledForPkg(pkg, configSnapshot)) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                overlays.showShieldBanner(
                    title = "Focus Lockout Active",
                    subtitle = "${store.lockClock.formatRemaining(lockoutRem)} left — take a break",
                    accentColorHex = ShieldOverlayManager.COLOR_AMBER,
                    durationMs = 1_600L
                )
                return
            }

            // Optional 5-second Intent Pause when opening configured apps fresh.
            if (configSnapshot.intentCheckEnabled && throttle.shouldShowIntentPrompt(pkg, configSnapshot, nowElapsed)) {
                overlays.showIntentPauseOverlay(
                    appLabel = friendlyAppName(pkg),
                    onConfirmIntent = { throttle.grantIntentGrace(pkg, SystemClock.elapsedRealtime()) },
                    onExitHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
            }
        }

        // Layer 2: Surgical Settings & Installer Anti-Tamper Guard (multi-window aware, activation-safe!)
        if (store.isTamperGuardCurrentlyEnforced() && pkg in SettingsTamperDetector.MONITORED_PACKAGES) {
            if (!throttle.shouldProcessEvent(pkg, isStateChange, nowElapsed)) return
            handleTamperGuardCheck(pkg, nowElapsed)
            return
        }

        // TYPE_VIEW_SCROLLED: handles "1-Reel Limit" swipe trap + scroll-velocity doomscroll guard
        if (isScroll) {
            val deltaY = ev.scrollDeltaY
            val deltaX = ev.scrollDeltaX
            val singleReelActiveForPkg = configSnapshot.singleReelLimitEnabled && isReelBlockEnabledForPkg(pkg, configSnapshot)
            val isFullScreenVerticalPager = isScrollFromFullScreenVerticalPager(ev, pkg)
            val scrollDecision = behavioral.onScrollEvent(
                pkg = pkg,
                fromIndex = ev.fromIndex,
                toIndex = ev.toIndex,
                scrollDeltaY = deltaY,
                nowElapsedMs = nowElapsed,
                velocityGuardEnabled = configSnapshot.velocityGuardEnabled,
                monitoredVelocityPackages = BehavioralGuards.DEFAULT_VELOCITY_PACKAGES,
                singleReelEnabled = singleReelActiveForPkg,
                isFullScreenVerticalPager = isFullScreenVerticalPager,
                scrollDeltaX = deltaX
            )
            if (scrollDecision.triggeredSingleReelLimit && singleReelActiveForPkg && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                val rootForEscape = rootInActiveWindow
                try {
                    val decision = buildSingleReelLimitDecision(
                        pkg = pkg,
                        reason = scrollDecision.reason,
                        config = configSnapshot,
                        returnToDm = scrollDecision.returnToDm
                    )
                    executeBlockDecision(decision, rootForEscape, pkg, nowElapsed)
                } finally {
                    safeRecycle(rootForEscape)
                }
                return
            }
            if (scrollDecision.triggeredVelocityDoomscroll && configSnapshot.velocityGuardEnabled && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                store.logEvent(AuditEventType.BLOCKED_FEED, friendlyAppName(pkg), scrollDecision.reason)
                FocusStatusWidgetProvider.updateAll(this)
                overlays.showFrictionPauseOverlay(
                    platform = friendlyAppName(pkg),
                    seconds = 5,
                    offerLockout = true,
                    onContinue = {},
                    onLockout30m = {
                        store.startTemporaryAppLockout(30)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    },
                    onExitHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
                return
            }
        }

        // Dedicated click handler: instant bottom-tab pre-emption + optional YouTube Shorts Shelf tap interception
        if (isClick && (configSnapshot.blockInstagramReels || configSnapshot.blockYouTubeShorts ||
                configSnapshot.blockYouTubeShortsShelf || configSnapshot.blockFacebookReels ||
                configSnapshot.blockSnapchatSpotlight)
        ) {
            val src = ev.source
            if (src != null) {
                try {
                    val snapshot = snapshotSingleNode(src, pkg)
                    val screenH = currentScreenHeight()
                    val tabDecision = ruleEngine.shouldBlockBottomTabClick(
                        clickedNode = snapshot,
                        config = configSnapshot,
                        screenHeight = screenH,
                        lastSafeInstagramTab = behavioral.getLastSafeInstagramTab(),
                        preferDmEscape = behavioral.isSingleReelFromDmContext(pkg, nowElapsed)
                    )
                    if (tabDecision != null) {
                        // Tapping the Reels/Shorts bottom tab ALWAYS revokes any DM-origin 1-Reel arm.
                        behavioral.onBottomReelsTabTapped(pkg)
                        if (throttle.canFireEscapeAction(pkg, nowElapsed)) {
                            val rootForEscape = rootInActiveWindow
                            try {
                                executeBlockDecision(tabDecision, rootForEscape, pkg, nowElapsed)
                            } finally {
                                safeRecycle(rootForEscape)
                            }
                            return
                        }
                    }
                    if (configSnapshot.blockYouTubeShortsShelf && ruleEngine.isYouTubePackage(pkg, configSnapshot)) {
                        val clickDecision = ruleEngine.shouldBlockYouTubeClick(snapshot, configSnapshot)
                        if (clickDecision != null && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                            executeBlockDecision(clickDecision, root = null, targetPkg = pkg, nowElapsed = nowElapsed)
                            return
                        }
                    }
                } finally {
                    safeRecycle(src)
                }
            }
        }

        if (!throttle.shouldProcessEvent(pkg, isStateChange, nowElapsed)) return

        val root = rootInActiveWindow ?: return
        try {
            val rootPkg = root.packageName?.toString().orEmpty().ifEmpty { pkg }
            if (!guardMasterEnabled || rootPkg !in watchedPackages) return

            val screenW = currentScreenWidth(root)
            val screenH = currentScreenHeight(root)
            val snapshot = snapshotTree(root, rootPkg)
            val nodes = snapshot.flatten()

            val isIg = rootPkg in RuleMatcherEngine.INSTAGRAM_PACKAGES
            val igSafeTabNow = if (isIg) ruleEngine.detectInstagramSafeTab(nodes, screenH) else InstagramSafeTab.UNKNOWN
            if (igSafeTabNow != InstagramSafeTab.UNKNOWN) {
                behavioral.recordLastSafeInstagramTab(igSafeTabNow)
            }
            val igDirectNow = isIg && ruleEngine.isInstagramDirectScreen(nodes, screenH)

            val preferDm = behavioral.isSingleReelFromDmContext(rootPkg, nowElapsed)
            var decision = ruleEngine.evaluate(
                root = snapshot,
                config = configSnapshot,
                focusedPackage = rootPkg,
                screenWidth = screenW,
                screenHeight = screenH,
                isKeyboardOpen = isKeyboardOpen(),
                lastSafeInstagramTab = behavioral.getLastSafeInstagramTab(),
                preferDmEscape = preferDm
            )

            if (decision == null) {
                if (igDirectNow) {
                    // Continuously arm 1-Reel allowance while inside IG DMs & reset any finished Reel #1.
                    behavioral.armFromInAppDm(
                        targetPkg = rootPkg,
                        nowElapsedMs = nowElapsed,
                        singleReelEnabled = configSnapshot.singleReelLimitEnabled && configSnapshot.blockInstagramReels
                    )
                } else if (isIg || ruleEngine.isYouTubePackage(rootPkg, configSnapshot)) {
                    // Left Reels back to Home / Profile / Search / Watch -> revoke stale 1-Reel allowance!
                    behavioral.onNonReelNonDmScreen(
                        targetPkg = rootPkg,
                        nowElapsedMs = nowElapsed,
                        isExplicitSafeTabSelected = (igSafeTabNow == InstagramSafeTab.HOME)
                    )
                }
                return
            }

            // 1-Reel Limit state machine for Instagram Reels & YouTube Shorts viewers (never bypasses Reels tab!)
            val isReelOrShortRule = decision.ruleId.startsWith("ig_reels") || decision.ruleId.startsWith("yt_shorts")
            if (isReelOrShortRule && configSnapshot.singleReelLimitEnabled) {
                val signature = ruleEngine.extractReelSignature(nodes)
                when (behavioral.checkSingleReelEntryOrContinuation(
                    pkg = rootPkg,
                    ruleId = decision.ruleId,
                    nowElapsedMs = nowElapsed,
                    singleReelEnabled = true,
                    reelSignature = signature
                )) {
                    SingleReelCheckResult.ALLOW_REEL_1 -> return
                    SingleReelCheckResult.TRIGGER_REEL_2_LIMIT -> {
                        decision = buildSingleReelLimitDecision(
                            pkg = rootPkg,
                            reason = "1-Reel limit reached — next Reel blocked",
                            config = configSnapshot,
                            returnToDm = behavioral.isSingleReelFromDmContext(rootPkg, nowElapsed)
                        )
                    }
                    SingleReelCheckResult.BLOCK -> {
                        // Proceed with standard block decision below.
                    }
                }
            }

            // Rage-tap 3x in 30s cooldown protection (only when Reels/Shorts blocking is ON for that app).
            val rageRem = behavioral.getRageCooldownRemainingMs(rootPkg, nowElapsed)
            if (rageRem > 0L && isReelBlockEnabledForPkg(rootPkg, configSnapshot)) {
                if (throttle.canFireEscapeAction(rootPkg, nowElapsed)) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    overlays.showShieldBanner(
                        title = "Cool-Down Active",
                        subtitle = "Too many quick retries — paused for ${store.lockClock.formatRemaining(rageRem)}",
                        accentColorHex = ShieldOverlayManager.COLOR_AMBER,
                        durationMs = 1_600L
                    )
                }
                return
            }

            if (throttle.canFireEscapeAction(rootPkg, nowElapsed)) {
                executeBlockDecision(decision, root, rootPkg, nowElapsed)
            }
        } finally {
            safeRecycle(root)
        }
    }

    private fun isKeyboardOpen(): Boolean {
        return try {
            windows?.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
        } catch (_: Exception) {
            false
        }
    }

    private fun handleTamperGuardCheck(eventPkg: String, nowElapsed: Long) {
        val windowSnapshots = ArrayList<UiNodeSnapshot>(4)
        if (tamperConfig.inspectAllWindows) {
            val interactiveWindows = windows
            if (!interactiveWindows.isNullOrEmpty()) {
                for (w in interactiveWindows) {
                    val wRoot = w.root ?: continue
                    try {
                        val wPkg = wRoot.packageName?.toString().orEmpty()
                        if (wPkg in SettingsTamperDetector.MONITORED_PACKAGES) {
                            windowSnapshots.add(snapshotTree(wRoot, wPkg))
                        }
                    } finally {
                        safeRecycle(wRoot)
                    }
                }
            }
        }

        if (windowSnapshots.isEmpty()) {
            val active = rootInActiveWindow ?: return
            try {
                val activePkg = active.packageName?.toString().orEmpty().ifEmpty { eventPkg }
                if (activePkg in SettingsTamperDetector.MONITORED_PACKAGES) {
                    windowSnapshots.add(snapshotTree(active, activePkg))
                }
            } finally {
                safeRecycle(active)
            }
        }

        // CRITICAL FIX: Pass live Device Admin status so activation is NEVER self-blocked!
        val adminActive = ProtectionHelpers.isDeviceAdminActive(this)
        val decision = tamperDetector.evaluateWindows(windowSnapshots, tamperConfig, isDeviceAdminActive = adminActive)
            ?: return
        if (!throttle.canFireEscapeAction("tamper_guard", nowElapsed)) return

        store.logEvent(
            AuditEventType.TAMPER_BLOCKED,
            decision.category.name.replace('_', ' '),
            "${decision.reason} (${decision.matchedPackage})"
        )
        FocusStatusWidgetProvider.updateAll(this)

        performGlobalAction(GLOBAL_ACTION_BACK)
        overlays.showShieldBanner(
            title = "IRONCLAD GUARD • BLOCKED",
            subtitle = "${decision.reason}\n${store.describeAvailableSafeUnlock()}",
            accentColorHex = ShieldOverlayManager.COLOR_RED,
            durationMs = 1_600L
        )

        val tamperGen = escapeGeneration.get()
        mainHandler.postDelayed({
            if (tamperGen != escapeGeneration.get() || !guardMasterEnabled || !store.isTamperGuardCurrentlyEnforced()) return@postDelayed
            val stillRoot = rootInActiveWindow ?: return@postDelayed
            try {
                val stillPkg = stillRoot.packageName?.toString().orEmpty()
                if (stillPkg in SettingsTamperDetector.MONITORED_PACKAGES) {
                    val snap = snapshotTree(stillRoot, stillPkg)
                    val stillAdminActive = ProtectionHelpers.isDeviceAdminActive(this)
                    if (tamperDetector.evaluateWindow(snap, tamperConfig, isDeviceAdminActive = stillAdminActive) != null) {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                }
            } finally {
                safeRecycle(stillRoot)
            }
        }, 250L)
    }

    private fun executeBlockDecision(
        decision: BlockDecision,
        root: AccessibilityNodeInfo?,
        targetPkg: String,
        nowElapsed: Long
    ) {
        val gen = escapeGeneration.incrementAndGet()
        var clickedTabLabel: String? = null
        var triedBackFirst = false

        when (decision.escapeStrategy) {
            EscapeStrategy.BACK_THEN_NAV -> {
                // Returning from a DM-shared Reel: Back goes directly to that exact DM thread!
                triedBackFirst = true
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            EscapeStrategy.CLICK_NAV_THEN_BACK -> {
                if (root != null && decision.preferredNavTargets.isNotEmpty()) {
                    val screenW = currentScreenWidth(root)
                    val screenH = currentScreenHeight(root)
                    clickedTabLabel = tryClickSafeBottomNavTab(root, targetPkg, decision, screenW, screenH)
                }
                if (clickedTabLabel == null) {
                    triedBackFirst = true
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
            EscapeStrategy.BACK_ONLY, EscapeStrategy.BACK_THEN_HOME -> {
                triedBackFirst = true
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }

        val scoreSuffix = if (decision.confidenceScore < 100) " [${decision.confidenceScore}%]" else ""
        store.logEvent(
            AuditEventType.BLOCKED_FEED,
            decision.platform,
            "${decision.reason}$scoreSuffix"
        )
        FocusStatusWidgetProvider.updateAll(this)

        val destinationSuffix = when {
            clickedTabLabel != null -> " → $clickedTabLabel"
            decision.escapeStrategy == EscapeStrategy.BACK_THEN_NAV -> " → DMs"
            else -> ""
        }

        val friction = behavioral.recordBlockAndEvaluateFriction(
            pkg = targetPkg,
            nowElapsedMs = nowElapsed,
            frictionGradientEnabled = ruleConfig.frictionGradientEnabled
        )
        when (friction) {
            FrictionAction.SILENT_REDIRECT -> {
                overlays.showShieldBanner(
                    title = "FocusScalpel • ${decision.platform}",
                    subtitle = "${decision.reason}$destinationSuffix",
                    accentColorHex = ShieldOverlayManager.COLOR_EMERALD,
                    durationMs = 1_500L
                )
            }
            FrictionAction.PAUSE_5S -> {
                overlays.showFrictionPauseOverlay(
                    platform = decision.platform,
                    seconds = 5,
                    offerLockout = false,
                    onContinue = {},
                    onLockout30m = {},
                    onExitHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
            }
            FrictionAction.PAUSE_15S_OFFER_LOCKOUT -> {
                overlays.showFrictionPauseOverlay(
                    platform = decision.platform,
                    seconds = 15,
                    offerLockout = true,
                    onContinue = {},
                    onLockout30m = {
                        store.startTemporaryAppLockout(30)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    },
                    onExitHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
            }
        }

        if (decision.escapeStrategy != EscapeStrategy.BACK_ONLY) {
            scheduleEscapeVerification(
                targetPkg = targetPkg,
                originalRuleId = decision.ruleId,
                attemptedTabClick = clickedTabLabel != null,
                triedBackFirst = triedBackFirst,
                generation = gen,
                attempt = 1
            )
        }
    }

    private fun scheduleEscapeVerification(
        targetPkg: String,
        originalRuleId: String,
        attemptedTabClick: Boolean,
        triedBackFirst: Boolean,
        generation: Int,
        attempt: Int
    ) {
        // Longer settle delays prevent premature GLOBAL_ACTION_HOME while Instagram/ColorOS animates!
        val delayMs = if (attempt == 1) 480L else 550L
        mainHandler.postDelayed({
            if (generation != escapeGeneration.get() || !guardMasterEnabled) return@postDelayed
            val cfg = ruleConfig
            if (!isRuleStillEnabled(originalRuleId, cfg)) return@postDelayed

            val currentRoot = rootInActiveWindow ?: return@postDelayed
            try {
                val curPkg = currentRoot.packageName?.toString().orEmpty()
                if (curPkg != targetPkg) return@postDelayed

                val screenW = currentScreenWidth(currentRoot)
                val screenH = currentScreenHeight(currentRoot)
                val snap = snapshotTree(currentRoot, curPkg)
                val nodes = snap.flatten()
                // Never escalate if the user already landed safely inside Instagram DMs!
                if (curPkg in RuleMatcherEngine.INSTAGRAM_PACKAGES && ruleEngine.isInstagramDirectScreen(nodes, screenH)) {
                    return@postDelayed
                }

                val stillBlocked = ruleEngine.evaluate(
                    root = snap,
                    config = cfg,
                    focusedPackage = curPkg,
                    screenWidth = screenW,
                    screenHeight = screenH,
                    isKeyboardOpen = isKeyboardOpen(),
                    lastSafeInstagramTab = behavioral.getLastSafeInstagramTab(),
                    preferDmEscape = triedBackFirst
                )
                if (stillBlocked == null || stillBlocked.confidenceScore < 65) return@postDelayed

                if (attempt == 1) {
                    if (attemptedTabClick) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    } else {
                        val clickedLabel = tryClickSafeBottomNavTab(currentRoot, curPkg, stillBlocked, screenW, screenH)
                        if (clickedLabel == null) {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                        }
                    }
                    scheduleEscapeVerification(
                        targetPkg = targetPkg,
                        originalRuleId = originalRuleId,
                        attemptedTabClick = !attemptedTabClick,
                        triedBackFirst = triedBackFirst,
                        generation = generation,
                        attempt = 2
                    )
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    overlays.showShieldBanner(
                        title = "FocusScalpel • ${stillBlocked.platform}",
                        subtitle = "Exited to Home after repeated retries",
                        accentColorHex = ShieldOverlayManager.COLOR_EMERALD,
                        durationMs = 1_500L
                    )
                }
            } finally {
                safeRecycle(currentRoot)
            }
        }, delayMs)
    }

    private fun tryClickSafeBottomNavTab(
        root: AccessibilityNodeInfo,
        targetPkg: String,
        decision: BlockDecision,
        screenW: Int,
        screenH: Int
    ): String? {
        val candidates = collectBottomBarNodes(root, screenW, screenH)
        if (candidates.isEmpty()) return null

        try {
            val isPortrait = screenH >= screenW
            val targetKind = RuleMatcherEngine.preferredTargetKind(decision.preferredNavTargets)
            val cached = behavioral.getCachedTabBounds(targetPkg, isPortrait, targetKind)
            val snapshots = candidates.map { snapshotSingleNode(it, targetPkg) }

            // Fast path: reuse verified cached tab rectangle ONLY if targetKind & label still match!
            if (cached != null) {
                val cachedIdx = snapshots.indexOfFirst { snap ->
                    !snap.isSelected &&
                        kotlin.math.abs(snap.boundsLeft - cached.left) <= 24 &&
                        kotlin.math.abs(snap.boundsTop - cached.top) <= 24 &&
                        matchesExpectedTabKind(snap, targetKind)
                }
                if (cachedIdx >= 0 && clickNodeOrParent(candidates[cachedIdx])) {
                    return cached.label.ifBlank { if (targetKind == "direct") "DMs" else "Home" }
                }
            }

            val chosen = ruleEngine.findSafeEscapeTarget(
                nodes = snapshots,
                preferredTargets = decision.preferredNavTargets,
                platform = decision.platform,
                screenWidth = screenW,
                screenHeight = screenH
            ) ?: return null

            val chosenIndex = snapshots.indexOfFirst {
                it.viewIdResourceName == chosen.viewIdResourceName &&
                    it.boundsLeft == chosen.boundsLeft &&
                    it.boundsTop == chosen.boundsTop &&
                    it.contentDescription == chosen.contentDescription &&
                    it.text == chosen.text
            }
            if (chosenIndex < 0) return null
            val clicked = clickNodeOrParent(candidates[chosenIndex])
            if (clicked) {
                val label = chosen.contentDescription.ifBlank { chosen.text }.ifBlank {
                    if (targetKind == "direct") "DMs" else "Home"
                }
                val chosenKind = when {
                    matchesExpectedTabKind(chosen, "direct") -> "direct"
                    matchesExpectedTabKind(chosen, "home") -> "home"
                    else -> targetKind
                }
                behavioral.cacheVerifiedTabBounds(
                    CachedTabBounds(
                        packageName = targetPkg,
                        orientationPortrait = isPortrait,
                        left = chosen.boundsLeft,
                        top = chosen.boundsTop,
                        right = chosen.boundsRight,
                        bottom = chosen.boundsBottom,
                        label = label,
                        targetKind = chosenKind
                    )
                )
                return label
            }
            return null
        } finally {
            for (node in candidates) {
                safeRecycle(node)
            }
        }
    }

    private fun matchesExpectedTabKind(node: UiNodeSnapshot, targetKind: String): Boolean {
        val id = node.shortIdLower
        val text = node.text.trim().lowercase()
        val desc = node.contentDescription.trim().lowercase()
        return when (targetKind) {
            "direct" -> id.contains("direct_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.DIRECT_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.DIRECT_LABELS)
            "home" -> id.contains("feed_tab") || id.contains("tab_home") || id.contains("pivot_home") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.HOME_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.HOME_LABELS)
            else -> true
        }
    }

    private fun isReelBlockEnabledForPkg(pkg: String, cfg: RuleConfig): Boolean = when {
        pkg in RuleMatcherEngine.INSTAGRAM_PACKAGES -> cfg.blockInstagramReels
        ruleEngine.isYouTubePackage(pkg, cfg) -> cfg.blockYouTubeShorts
        else -> false
    }

    private fun isRuleStillEnabled(ruleId: String, cfg: RuleConfig): Boolean = when {
        ruleId == "single_reel_limit" -> cfg.singleReelLimitEnabled && (cfg.blockInstagramReels || cfg.blockYouTubeShorts)
        ruleId.startsWith("ig_reels") -> cfg.blockInstagramReels
        ruleId == "ig_explore" -> cfg.blockInstagramExplore
        ruleId == "ig_stories" -> cfg.blockInstagramStories
        ruleId == "yt_shorts_shelf_tap" -> cfg.blockYouTubeShortsShelf
        ruleId.startsWith("yt_shorts") -> cfg.blockYouTubeShorts
        ruleId.startsWith("fb_reels") -> cfg.blockFacebookReels
        ruleId.startsWith("snap_spotlight") -> cfg.blockSnapchatSpotlight
        ruleId.startsWith("browser_") || ruleId.startsWith("embedded_") -> cfg.blockBrowserShortsUrls || cfg.blockEmbeddedWebViews
        else -> true
    }

    private fun buildSingleReelLimitDecision(
        pkg: String,
        reason: String,
        config: RuleConfig,
        returnToDm: Boolean
    ): BlockDecision {
        val isIg = pkg in RuleMatcherEngine.INSTAGRAM_PACKAGES
        val targets = if (isIg) {
            ruleEngine.resolveInstagramEscapeTargets(
                config = config,
                lastSafeTab = if (returnToDm) InstagramSafeTab.DIRECT else behavioral.getLastSafeInstagramTab(),
                preferDmEscape = returnToDm
            )
        } else {
            RuleMatcherEngine.YOUTUBE_ESCAPE_TABS
        }
        return BlockDecision(
            ruleId = "single_reel_limit",
            platform = friendlyAppName(pkg),
            reason = reason,
            escapeStrategy = if (returnToDm) EscapeStrategy.BACK_THEN_NAV else EscapeStrategy.CLICK_NAV_THEN_BACK,
            preferredNavTargets = targets,
            confidenceScore = 100
        )
    }

    private fun isScrollFromFullScreenVerticalPager(ev: AccessibilityEvent, fallbackPkg: String): Boolean {
        val src = ev.source ?: return true
        return try {
            val id = src.viewIdResourceName.orEmpty().lowercase()
            if (NON_REEL_SCROLL_IDS.any { id.contains(it) }) {
                return false
            }
            val rect = Rect()
            src.getBoundsInScreen(rect)
            val screenH = currentScreenHeight()
            val screenW = currentScreenWidth()
            if (rect.height() > 0 && screenH > 0 && rect.height() < (screenH * 0.50f)) {
                return false
            }
            if (rect.width() > 0 && screenW > 0 && rect.width() < (screenW * 0.55f)) {
                return false
            }
            true
        } catch (_: Exception) {
            true
        } finally {
            safeRecycle(src)
        }
    }

    companion object {
        private val NON_REEL_SCROLL_IDS = listOf(
            "direct_inbox",
            "direct_thread",
            "thread_list",
            "message_list",
            "comment",
            "bottom_sheet",
            "search_result"
        )
    }

    private fun collectBottomBarNodes(
        root: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int
    ): List<AccessibilityNodeInfo> {
        if (screenH <= 0) return emptyList()
        val results = ArrayList<AccessibilityNodeInfo>(24)
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        val owned = ArrayList<AccessibilityNodeInfo>(64)
        val rect = Rect()
        val minCenterY = (screenH * 0.82f).toInt()
        val maxNodeHeight = (screenH * 0.16f).toInt()
        val maxNodeWidth = (screenW * 0.42f).toInt()

        queue.addLast(root to 0)
        var visited = 0
        try {
            while (queue.isNotEmpty() && visited < 550) {
                val (node, depth) = queue.removeFirst()
                visited++
                node.getBoundsInScreen(rect)
                val w = rect.width()
                val h = rect.height()
                val inBottomZone = rect.bottom >= (screenH * 0.88f).toInt()

                if (node !== root && node.isVisibleToUser &&
                    rect.centerY() >= minCenterY &&
                    h in 1..maxNodeHeight &&
                    w in 1..maxNodeWidth
                ) {
                    results.add(node)
                }

                if (depth < 14 && (depth <= 2 || inBottomZone)) {
                    val count = node.childCount
                    for (i in 0 until count) {
                        val child = node.getChild(i) ?: continue
                        owned.add(child)
                        queue.addLast(child to (depth + 1))
                    }
                }
            }
        } finally {
            val kept = HashSet<AccessibilityNodeInfo>(results)
            for (n in owned) {
                if (n !in kept) safeRecycle(n)
            }
        }
        return results
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        var p = node.parent
        var hops = 0
        while (p != null && hops < 3) {
            if (p.isClickable && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                safeRecycle(p)
                return true
            }
            val next = p.parent
            safeRecycle(p)
            p = next
            hops++
        }
        return false
    }

    private fun captureNodeForInspector(ev: AccessibilityEvent, pkg: String) {
        val src = ev.source ?: return
        try {
            val snap = InspectedNodeSnapshot(
                packageName = pkg,
                viewId = src.viewIdResourceName.orEmpty(),
                className = src.className?.toString().orEmpty(),
                text = src.text?.toString().orEmpty().take(80),
                contentDescription = src.contentDescription?.toString().orEmpty().take(80),
                isSelected = src.isSelected,
                capturedWallMs = System.currentTimeMillis()
            )
            store.updateLastInspectedNode(snap)
            overlays.updateInspectorPill(enabled = true, node = snap)
        } finally {
            safeRecycle(src)
        }
    }

    private fun currentScreenWidth(root: AccessibilityNodeInfo? = null): Int {
        val dmW = resources.displayMetrics.widthPixels
        if (root == null) return dmW
        val rect = Rect()
        root.getBoundsInScreen(rect)
        return maxOf(dmW, rect.right)
    }

    private fun currentScreenHeight(root: AccessibilityNodeInfo? = null): Int {
        val dmH = resources.displayMetrics.heightPixels
        if (root == null) return dmH
        val rect = Rect()
        root.getBoundsInScreen(rect)
        return maxOf(dmH, rect.bottom)
    }

    private fun snapshotSingleNode(node: AccessibilityNodeInfo, fallbackPkg: String): UiNodeSnapshot {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return UiNodeSnapshot(
            packageName = node.packageName?.toString().orEmpty().ifEmpty { fallbackPkg },
            viewIdResourceName = node.viewIdResourceName.orEmpty(),
            className = node.className?.toString().orEmpty(),
            text = node.text?.toString().orEmpty(),
            contentDescription = node.contentDescription?.toString().orEmpty(),
            isSelected = node.isSelected,
            isFocused = node.isFocused,
            isEditable = node.isEditable,
            isVisibleToUser = node.isVisibleToUser,
            isClickable = node.isClickable,
            isScrollable = node.isScrollable,
            boundsLeft = rect.left,
            boundsTop = rect.top,
            boundsRight = rect.right,
            boundsBottom = rect.bottom
        )
    }

    private fun snapshotTree(root: AccessibilityNodeInfo, fallbackPkg: String): UiNodeSnapshot {
        val maxNodes = UiNodeSnapshot.DEFAULT_MAX_NODES
        val maxDepth = UiNodeSnapshot.DEFAULT_MAX_DEPTH

        class PendingNode(
            val info: AccessibilityNodeInfo,
            val depth: Int,
            val snapshot: UiNodeSnapshot,
            val childrenOut: MutableList<PendingNode>,
            val isRoot: Boolean
        )

        val rootSnap = snapshotSingleNode(root, fallbackPkg)
        val rootPending = PendingNode(root, 0, rootSnap, ArrayList(), isRoot = true)
        val queue = ArrayDeque<PendingNode>()
        val allPending = ArrayList<PendingNode>(128)
        queue.addLast(rootPending)
        allPending.add(rootPending)

        var count = 1
        while (queue.isNotEmpty() && count < maxNodes) {
            val current = queue.removeFirst()
            if (current.depth >= maxDepth) {
                if (!current.isRoot) safeRecycle(current.info)
                continue
            }
            val childCount = current.info.childCount
            for (i in 0 until childCount) {
                if (count >= maxNodes) break
                val child = current.info.getChild(i) ?: continue
                if (!child.isVisibleToUser) {
                    safeRecycle(child)
                    continue
                }
                count++
                val snap = snapshotSingleNode(child, fallbackPkg)
                val pending = PendingNode(child, current.depth + 1, snap, ArrayList(), isRoot = false)
                current.childrenOut.add(pending)
                queue.addLast(pending)
                allPending.add(pending)
            }
            if (!current.isRoot) safeRecycle(current.info)
        }
        while (queue.isNotEmpty()) {
            val rem = queue.removeFirst()
            if (!rem.isRoot) safeRecycle(rem.info)
        }

        val builtMap = IdentityHashMap<PendingNode, UiNodeSnapshot>(allPending.size)
        for (i in allPending.lastIndex downTo 0) {
            val p = allPending[i]
            val finalChildren = if (p.childrenOut.isEmpty()) {
                emptyList()
            } else {
                p.childrenOut.map { builtMap[it] ?: it.snapshot }
            }
            builtMap[p] = p.snapshot.copy(children = finalChildren)
        }
        return builtMap[rootPending] ?: rootSnap
    }

    private fun friendlyAppName(pkg: String): String = when {
        pkg.contains("youtube") -> "YouTube"
        pkg.contains("instagram") -> "Instagram"
        pkg.contains("facebook") -> "Facebook"
        pkg.contains("snapchat") -> "Snapchat"
        pkg.contains("reddit") -> "Reddit"
        pkg.contains("twitter") -> "X"
        pkg.contains("pinterest") -> "Pinterest"
        pkg.contains("linkedin") -> "LinkedIn"
        else -> pkg.substringAfterLast('.')
    }

    @Suppress("DEPRECATION")
    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            runCatching { node.recycle() }
        }
    }
}
