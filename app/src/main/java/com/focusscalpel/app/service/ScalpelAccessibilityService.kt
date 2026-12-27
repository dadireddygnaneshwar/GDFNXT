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
import com.focusscalpel.app.core.RuleConfig
import com.focusscalpel.app.core.RuleMatcherEngine
import com.focusscalpel.app.core.SettingsTamperDetector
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

/**
 * Surgical anti-doomscroll & anti-tamper AccessibilityService (v1.2.0).
 *
 * Fast-path contract:
 * 1. Immediately return if event.packageName is NOT in the active watched HashSet.
 * 2. Debounce TYPE_WINDOW_CONTENT_CHANGED (140 ms/package); keep STATE_CHANGED & CLICKED instant.
 * 3. BFS traversal guarantees top header & bottom navigation bar survive deep feed trees.
 * 4. Geometry-verified safe tab escape + escalating verification ladder (Tab -> Back -> Home).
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
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var store: FocusStore
    private lateinit var overlays: ShieldOverlayManager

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
            strictArmed = store.isStrictModeArmed()
        )
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(timeTickReceiver) }
        runCatching { unregisterReceiver(packageAddedReceiver) }
        overlays.dismissAll()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {
        overlays.dismissAll()
    }

    private fun refreshCachedConfig() {
        val nextRule = store.loadRuleConfig()
        val nextTamper = store.loadTamperGuardConfig()
        val nextSchedule = store.loadFocusSchedule()
        val tamperArmed = store.isTamperGuardCurrentlyEnforced()
        val nextInspector = store.isLiveNodeInspectorEnabled()

        ruleConfig = nextRule
        tamperConfig = nextTamper
        scheduleConfig = nextSchedule
        watchedPackages = ruleEngine.buildWatchedPackages(nextRule, tamperArmed)
        inspectorEnabled = nextInspector

        if (!nextInspector) {
            overlays.updateInspectorPill(enabled = false, node = null)
        }
        val showWindDownDim = nextSchedule.windDownDimCue && nextSchedule.isWindDownNow(ZonedDateTime.now())
        overlays.updateWindDownDimCue(showWindDownDim)

        NotificationHelper.updatePersistentGuardNotification(
            this,
            enabled = store.isPersistentNotificationEnabled(),
            strictArmed = store.isStrictModeArmed()
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString() ?: return

        // FAST-PATH LINE 1: Ignore all unmonitored packages immediately before touching any view tree.
        if (pkg !in watchedPackages && !inspectorEnabled) return
        if (pkg == packageName) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val isStateChange = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val isClick = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val isScroll = ev.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED

        if (inspectorEnabled) {
            captureNodeForInspector(ev, pkg)
        }

        if (pkg !in watchedPackages) return

        // Track messaging origins for "1-Reel Limit" single-watch allowance
        if (isStateChange && pkg != lastForegroundPkg) {
            val prevPkg = lastForegroundPkg
            lastForegroundPkg = pkg
            if (pkg in BehavioralGuards.SAFE_MESSAGING_ORIGINS) {
                behavioral.recordForegroundApp(pkg, nowElapsed, isSafeMessagingOrigin = true)
            } else if ((pkg in RuleMatcherEngine.INSTAGRAM_PACKAGES || ruleEngine.isYouTubePackage(pkg, ruleConfig)) &&
                (prevPkg in BehavioralGuards.SAFE_MESSAGING_ORIGINS || behavioral.wasRecentlyInMessagingOrigin(nowElapsed))
            ) {
                behavioral.grantSingleReelFromSafeOrigin(pkg, nowElapsed, ruleConfig.singleReelLimitEnabled)
            }

            // Enforce active 30-min extra Focus Lockout if triggered by Friction Gradient
            val lockoutRem = store.getTemporaryLockoutRemainingMs()
            if (lockoutRem > 0L && (pkg in RuleMatcherEngine.INSTAGRAM_PACKAGES || ruleEngine.isYouTubePackage(pkg, ruleConfig))) {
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
            if (throttle.shouldShowIntentPrompt(pkg, ruleConfig, nowElapsed)) {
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
            val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) ev.scrollDeltaY else 0
            val scrollDecision = behavioral.onScrollEvent(
                pkg = pkg,
                fromIndex = ev.fromIndex,
                toIndex = ev.toIndex,
                scrollDeltaY = deltaY,
                nowElapsedMs = nowElapsed,
                velocityGuardEnabled = ruleConfig.velocityGuardEnabled,
                monitoredVelocityPackages = BehavioralGuards.DEFAULT_VELOCITY_PACKAGES
            )
            if (scrollDecision.triggeredSingleReelLimit && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                val rootForEscape = rootInActiveWindow
                try {
                    val decision = BlockDecision(
                        ruleId = "single_reel_limit",
                        platform = friendlyAppName(pkg),
                        reason = scrollDecision.reason,
                        escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                        preferredNavTargets = if (pkg in RuleMatcherEngine.INSTAGRAM_PACKAGES) {
                            RuleMatcherEngine.INSTAGRAM_ESCAPE_TABS
                        } else {
                            RuleMatcherEngine.YOUTUBE_ESCAPE_TABS
                        }
                    )
                    executeBlockDecision(decision, rootForEscape, pkg, nowElapsed)
                } finally {
                    safeRecycle(rootForEscape)
                }
                return
            }
            if (scrollDecision.triggeredVelocityDoomscroll && throttle.canFireEscapeAction(pkg, nowElapsed)) {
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
        if (isClick && (ruleConfig.blockInstagramReels || ruleConfig.blockYouTubeShorts ||
                ruleConfig.blockYouTubeShortsShelf || ruleConfig.blockFacebookReels ||
                ruleConfig.blockSnapchatSpotlight)
        ) {
            val src = ev.source
            if (src != null) {
                try {
                    val snapshot = snapshotSingleNode(src, pkg)
                    val screenH = currentScreenHeight()
                    val tabDecision = ruleEngine.shouldBlockBottomTabClick(snapshot, ruleConfig, screenH)
                    if (tabDecision != null && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                        val rootForEscape = rootInActiveWindow
                        try {
                            executeBlockDecision(tabDecision, rootForEscape, pkg, nowElapsed)
                        } finally {
                            safeRecycle(rootForEscape)
                        }
                        return
                    }
                    if (ruleConfig.blockYouTubeShortsShelf && ruleEngine.isYouTubePackage(pkg, ruleConfig)) {
                        val clickDecision = ruleEngine.shouldBlockYouTubeClick(snapshot, ruleConfig)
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
            if (rootPkg !in watchedPackages) return

            // Allow a single Reel/Short opened from DMs/WhatsApp when 1-Reel Limit is enabled
            if (ruleConfig.singleReelLimitEnabled && behavioral.isSingleReelAllowanceActive(rootPkg, nowElapsed)) {
                return
            }

            // Rage-tap 3x in 30s cooldown protection
            val rageRem = behavioral.getRageCooldownRemainingMs(rootPkg, nowElapsed)
            if (rageRem > 0L && (rootPkg in RuleMatcherEngine.INSTAGRAM_PACKAGES || ruleEngine.isYouTubePackage(rootPkg, ruleConfig))) {
                val screenW = currentScreenWidth(root)
                val screenH = currentScreenHeight(root)
                val snapshot = snapshotTree(root, rootPkg)
                val probe = ruleEngine.evaluate(snapshot, ruleConfig, rootPkg, screenW, screenH, isKeyboardOpen())
                if (probe != null && throttle.canFireEscapeAction(rootPkg, nowElapsed)) {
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

            val screenW = currentScreenWidth(root)
            val screenH = currentScreenHeight(root)
            val snapshot = snapshotTree(root, rootPkg)
            val decision = ruleEngine.evaluate(
                root = snapshot,
                config = ruleConfig,
                focusedPackage = rootPkg,
                screenWidth = screenW,
                screenHeight = screenH,
                isKeyboardOpen = isKeyboardOpen()
            )
            if (decision != null && throttle.canFireEscapeAction(rootPkg, nowElapsed)) {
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

        mainHandler.postDelayed({
            if (!store.isTamperGuardCurrentlyEnforced()) return@postDelayed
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
        }, 150L)
    }

    private fun executeBlockDecision(
        decision: BlockDecision,
        root: AccessibilityNodeInfo?,
        targetPkg: String,
        nowElapsed: Long
    ) {
        var escapedByTabClick = false
        if (decision.escapeStrategy == EscapeStrategy.CLICK_NAV_THEN_BACK &&
            root != null &&
            decision.preferredNavTargets.isNotEmpty()
        ) {
            val screenW = currentScreenWidth(root)
            val screenH = currentScreenHeight(root)
            escapedByTabClick = tryClickSafeBottomNavTab(root, targetPkg, decision, screenW, screenH)
        }

        if (!escapedByTabClick) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        val scoreSuffix = if (decision.confidenceScore < 100) " [${decision.confidenceScore}%]" else ""
        store.logEvent(
            AuditEventType.BLOCKED_FEED,
            decision.platform,
            "${decision.reason}$scoreSuffix"
        )
        FocusStatusWidgetProvider.updateAll(this)

        val friction = behavioral.recordBlockAndEvaluateFriction(
            pkg = targetPkg,
            nowElapsedMs = nowElapsed,
            frictionGradientEnabled = ruleConfig.frictionGradientEnabled
        )
        when (friction) {
            FrictionAction.SILENT_REDIRECT -> {
                overlays.showShieldBanner(
                    title = "FocusScalpel • ${decision.platform}",
                    subtitle = if (escapedByTabClick) "${decision.reason} → Home" else decision.reason,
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

        scheduleEscapeVerification(targetPkg, decision.ruleId, attemptedTabClick = escapedByTabClick, attempt = 1)
    }

    private fun scheduleEscapeVerification(
        targetPkg: String,
        originalRuleId: String,
        attemptedTabClick: Boolean,
        attempt: Int
    ) {
        val delayMs = if (attempt == 1) 240L else 300L
        mainHandler.postDelayed({
            val currentRoot = rootInActiveWindow ?: return@postDelayed
            try {
                val curPkg = currentRoot.packageName?.toString().orEmpty()
                if (curPkg != targetPkg) return@postDelayed

                val screenW = currentScreenWidth(currentRoot)
                val screenH = currentScreenHeight(currentRoot)
                val snap = snapshotTree(currentRoot, curPkg)
                val stillBlocked = ruleEngine.evaluate(snap, ruleConfig, curPkg, screenW, screenH, isKeyboardOpen())
                if (stillBlocked == null) return@postDelayed

                if (attempt == 1) {
                    if (attemptedTabClick) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    } else {
                        val clicked = tryClickSafeBottomNavTab(currentRoot, curPkg, stillBlocked, screenW, screenH)
                        if (!clicked) {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                        }
                    }
                    scheduleEscapeVerification(targetPkg, originalRuleId, attemptedTabClick = false, attempt = 2)
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    overlays.showShieldBanner(
                        title = "FocusScalpel • ${stillBlocked.platform}",
                        subtitle = "Exited to Home to stop infinite scroll",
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
    ): Boolean {
        val candidates = collectBottomBarNodes(root, screenW, screenH)
        if (candidates.isEmpty()) return false

        try {
            val isPortrait = screenH >= screenW
            val cached = behavioral.getCachedTabBounds(targetPkg, isPortrait)
            val snapshots = candidates.map { snapshotSingleNode(it, targetPkg) }

            // Fast path: reuse verified cached Home tab rectangle if still present & unselected.
            if (cached != null) {
                val cachedIdx = snapshots.indexOfFirst {
                    !it.isSelected &&
                        kotlin.math.abs(it.boundsLeft - cached.left) <= 24 &&
                        kotlin.math.abs(it.boundsTop - cached.top) <= 24
                }
                if (cachedIdx >= 0 && clickNodeOrParent(candidates[cachedIdx])) {
                    return true
                }
            }

            val chosen = ruleEngine.findSafeEscapeTarget(
                nodes = snapshots,
                preferredTargets = decision.preferredNavTargets,
                platform = decision.platform,
                screenWidth = screenW,
                screenHeight = screenH
            ) ?: return false

            val chosenIndex = snapshots.indexOfFirst {
                it.viewIdResourceName == chosen.viewIdResourceName &&
                    it.boundsLeft == chosen.boundsLeft &&
                    it.boundsTop == chosen.boundsTop &&
                    it.contentDescription == chosen.contentDescription &&
                    it.text == chosen.text
            }
            if (chosenIndex < 0) return false
            val clicked = clickNodeOrParent(candidates[chosenIndex])
            if (clicked) {
                behavioral.cacheVerifiedTabBounds(
                    CachedTabBounds(
                        packageName = targetPkg,
                        orientationPortrait = isPortrait,
                        left = chosen.boundsLeft,
                        top = chosen.boundsTop,
                        right = chosen.boundsRight,
                        bottom = chosen.boundsBottom,
                        label = chosen.contentDescription.ifBlank { chosen.text }
                    )
                )
            }
            return clicked
        } finally {
            for (node in candidates) {
                safeRecycle(node)
            }
        }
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
