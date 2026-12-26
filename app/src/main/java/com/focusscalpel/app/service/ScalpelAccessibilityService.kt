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
import com.focusscalpel.app.core.BlockDecision
import com.focusscalpel.app.core.EscapeStrategy
import com.focusscalpel.app.core.EventThrottleAndIntent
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
import com.focusscalpel.app.worker.ClockHeartbeatWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Surgical anti-doomscroll & anti-tamper AccessibilityService.
 *
 * Fast-path contract:
 * 1. Immediately return if event.packageName is NOT in the active watched HashSet.
 * 2. Debounce TYPE_WINDOW_CONTENT_CHANGED (140 ms/package); keep TYPE_WINDOW_STATE_CHANGED instant.
 * 3. Cap traversal depth & node count; recycle AccessibilityNodeInfo references cleanly.
 */
class ScalpelAccessibilityService : AccessibilityService() {

    private val ruleEngine = RuleMatcherEngine()
    private val tamperDetector = SettingsTamperDetector()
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
    private var watchedPackages: HashSet<String> = HashSet()
    @Volatile
    private var inspectorEnabled = false
    @Volatile
    private var lastForegroundPkg = ""

    private val timeTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_TIME_TICK || intent.action == Intent.ACTION_SCREEN_ON) {
                val unlocked = store.tickMonotonicClock()
                if (unlocked) {
                    NotificationHelper.postMaintenanceUnlockedNotification(applicationContext)
                }
                refreshCachedConfig()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = FocusStore.get(this)
        overlays = ShieldOverlayManager(this)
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
        ClockHeartbeatWorker.schedule(this)
        NotificationHelper.updatePersistentGuardNotification(
            this,
            enabled = store.isPersistentNotificationEnabled(),
            strictArmed = store.isStrictModeArmed()
        )
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(timeTickReceiver) }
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
        val tamperArmed = store.isTamperGuardCurrentlyEnforced()
        val nextInspector = store.isLiveNodeInspectorEnabled()

        ruleConfig = nextRule
        tamperConfig = nextTamper
        watchedPackages = ruleEngine.buildWatchedPackages(nextRule, tamperArmed)
        inspectorEnabled = nextInspector

        if (!nextInspector) {
            overlays.updateInspectorPill(enabled = false, node = null)
        }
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

        // Never block FocusScalpel itself.
        if (pkg == packageName) return

        val nowElapsed = SystemClock.elapsedRealtime()
        val isStateChange = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val isClick = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED

        // Update optional Live Node Inspector pill when explicitly enabled by the user.
        if (inspectorEnabled) {
            captureNodeForInspector(ev, pkg)
        }

        // Re-check fast-path if inspector was the only reason we passed line 1.
        if (pkg !in watchedPackages) return

        // Optional 5-second Intent Pause when opening configured apps fresh.
        if (isStateChange && pkg != lastForegroundPkg) {
            lastForegroundPkg = pkg
            if (throttle.shouldShowIntentPrompt(pkg, ruleConfig, nowElapsed)) {
                val appLabel = friendlyAppName(pkg)
                overlays.showIntentPauseOverlay(
                    appLabel = appLabel,
                    onConfirmIntent = {
                        throttle.grantIntentGrace(pkg, SystemClock.elapsedRealtime())
                    },
                    onExitHome = {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                )
            }
        }

        // Layer 2: Surgical Settings & Installer Anti-Tamper Guard (multi-window aware).
        if (store.isTamperGuardCurrentlyEnforced() && pkg in SettingsTamperDetector.MONITORED_PACKAGES) {
            if (!throttle.shouldProcessEvent(pkg, isStateChange, nowElapsed)) return
            handleTamperGuardCheck(pkg, nowElapsed)
            return
        }

        // Dedicated click handler for optional YouTube Shorts Shelf tap interception.
        if (isClick && ruleConfig.blockYouTubeShortsShelf && ruleEngine.isYouTubePackage(pkg, ruleConfig)) {
            val src = ev.source
            if (src != null) {
                try {
                    val snapshot = snapshotSingleNode(src, pkg)
                    val clickDecision = ruleEngine.shouldBlockYouTubeClick(snapshot, ruleConfig)
                    if (clickDecision != null && throttle.canFireEscapeAction(pkg, nowElapsed)) {
                        executeBlockDecision(clickDecision, root = null)
                        return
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
            val snapshot = snapshotTree(root, rootPkg)
            val decision = ruleEngine.evaluate(snapshot, ruleConfig, rootPkg)
            if (decision != null && throttle.canFireEscapeAction(rootPkg, nowElapsed)) {
                executeBlockDecision(decision, root)
            }
        } finally {
            safeRecycle(root)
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

        val decision = tamperDetector.evaluateWindows(windowSnapshots, tamperConfig) ?: return
        if (!throttle.canFireEscapeAction("tamper_guard", nowElapsed)) return

        store.logEvent(
            AuditEventType.TAMPER_BLOCKED,
            decision.category.name.replace('_', ' '),
            "${decision.reason} (${decision.matchedPackage})"
        )

        performGlobalAction(GLOBAL_ACTION_BACK)
        overlays.showShieldBanner(
            title = "IRONCLAD GUARD • BLOCKED",
            subtitle = "${decision.reason}\n${store.describeAvailableSafeUnlock()}",
            accentColorHex = ShieldOverlayManager.COLOR_RED,
            durationMs = 1_600L
        )

        // Escalate to HOME after 150 ms if the blocked Settings/Installer screen is still visible.
        mainHandler.postDelayed({
            if (!store.isTamperGuardCurrentlyEnforced()) return@postDelayed
            val stillRoot = rootInActiveWindow ?: return@postDelayed
            try {
                val stillPkg = stillRoot.packageName?.toString().orEmpty()
                if (stillPkg in SettingsTamperDetector.MONITORED_PACKAGES) {
                    val snap = snapshotTree(stillRoot, stillPkg)
                    if (tamperDetector.evaluateWindow(snap, tamperConfig) != null) {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    }
                }
            } finally {
                safeRecycle(stillRoot)
            }
        }, 150L)
    }

    private fun executeBlockDecision(decision: BlockDecision, root: AccessibilityNodeInfo?) {
        var escapedByTabClick = false
        if (decision.escapeStrategy == EscapeStrategy.CLICK_NAV_THEN_BACK &&
            root != null &&
            decision.preferredNavTargets.isNotEmpty()
        ) {
            escapedByTabClick = tryClickNavTarget(root, decision.preferredNavTargets)
        }

        if (!escapedByTabClick) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        store.logEvent(
            AuditEventType.BLOCKED_FEED,
            decision.platform,
            decision.reason
        )
        overlays.showShieldBanner(
            title = "FocusScalpel • ${decision.platform}",
            subtitle = decision.reason,
            accentColorHex = ShieldOverlayManager.COLOR_EMERALD,
            durationMs = 1_500L
        )
    }

    private fun tryClickNavTarget(root: AccessibilityNodeInfo, targets: List<String>): Boolean {
        for (label in targets) {
            val found = root.findAccessibilityNodeInfosByText(label)
            if (!found.isNullOrEmpty()) {
                var clickedAny = false
                try {
                    for (node in found) {
                        if (clickNodeOrParent(node)) {
                            clickedAny = true
                            break
                        }
                    }
                } finally {
                    for (node in found) {
                        safeRecycle(node)
                    }
                }
                if (clickedAny) return true
            }
            // Fallback: contentDescription scan within shallow depth
            val byDesc = findClickableByDescription(root, label.lowercase(), depth = 0, maxDepth = 10)
            if (byDesc != null) {
                val clicked = clickNodeOrParent(byDesc)
                safeRecycle(byDesc)
                if (clicked) return true
            }
        }
        return false
    }

    private fun findClickableByDescription(
        node: AccessibilityNodeInfo,
        targetLower: String,
        depth: Int,
        maxDepth: Int
    ): AccessibilityNodeInfo? {
        if (depth > maxDepth || !node.isVisibleToUser) return null
        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
        if ((desc == targetLower || text == targetLower) && (node.isClickable || node.parent != null)) {
            return node
        }
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            val match = findClickableByDescription(child, targetLower, depth + 1, maxDepth)
            if (match != null) {
                if (match !== child) safeRecycle(child)
                return match
            }
            safeRecycle(child)
        }
        return null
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

    private fun snapshotTree(
        node: AccessibilityNodeInfo,
        fallbackPkg: String,
        depth: Int = 0,
        counter: IntArray = IntArray(1)
    ): UiNodeSnapshot {
        counter[0]++
        val base = snapshotSingleNode(node, fallbackPkg)
        if (depth >= UiNodeSnapshot.DEFAULT_MAX_DEPTH || counter[0] >= UiNodeSnapshot.DEFAULT_MAX_NODES) {
            return base
        }
        val childCount = node.childCount
        if (childCount <= 0) return base
        val children = ArrayList<UiNodeSnapshot>(childCount.coerceAtMost(24))
        for (i in 0 until childCount) {
            if (counter[0] >= UiNodeSnapshot.DEFAULT_MAX_NODES) break
            val child = node.getChild(i) ?: continue
            try {
                if (child.isVisibleToUser) {
                    children.add(snapshotTree(child, fallbackPkg, depth + 1, counter))
                }
            } finally {
                safeRecycle(child)
            }
        }
        return base.copy(children = children)
    }

    private fun friendlyAppName(pkg: String): String = when {
        pkg.contains("youtube") -> "YouTube"
        pkg.contains("instagram") -> "Instagram"
        pkg.contains("facebook") -> "Facebook"
        pkg.contains("snapchat") -> "Snapchat"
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
