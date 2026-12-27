package com.focusscalpel.app.core

/**
 * Pure-Kotlin immutable snapshot of an AccessibilityNodeInfo tree node.
 * Allows exhaustive JVM unit testing of blocking and anti-tamper engines
 * without Android framework mocks.
 */
data class UiNodeSnapshot(
    val packageName: String,
    val viewIdResourceName: String = "",
    val className: String = "",
    val text: String = "",
    val contentDescription: String = "",
    val isSelected: Boolean = false,
    val isFocused: Boolean = false,
    val isEditable: Boolean = false,
    val isVisibleToUser: Boolean = true,
    val isClickable: Boolean = false,
    val isScrollable: Boolean = false,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val children: List<UiNodeSnapshot> = emptyList()
) {
    val width: Int get() = (boundsRight - boundsLeft).coerceAtLeast(0)
    val height: Int get() = (boundsBottom - boundsTop).coerceAtLeast(0)
    val centerX: Int get() = (boundsLeft + boundsRight) / 2
    val centerY: Int get() = (boundsTop + boundsBottom) / 2
    val hasBounds: Boolean get() = width > 0 || height > 0

    /** Lowercased simple resource id after ":id/", or full string if no separator. */
    val shortIdLower: String
        get() {
            val raw = viewIdResourceName
            if (raw.isEmpty()) return ""
            val idx = raw.indexOf(":id/")
            return (if (idx >= 0) raw.substring(idx + 4) else raw).lowercase()
        }

    /**
     * Breadth-first traversal so shallow window chrome (top action bar and bottom
     * navigation bar) is always captured before deep video/comment subtrees consume maxNodes.
     */
    fun flatten(
        maxDepth: Int = DEFAULT_MAX_DEPTH,
        maxNodes: Int = DEFAULT_MAX_NODES,
        includeInvisible: Boolean = false
    ): List<UiNodeSnapshot> {
        val result = ArrayList<UiNodeSnapshot>(96)
        val queue = ArrayDeque<Pair<UiNodeSnapshot, Int>>()
        queue.addLast(this to 0)
        while (queue.isNotEmpty() && result.size < maxNodes) {
            val (node, depth) = queue.removeFirst()
            if (!includeInvisible && !node.isVisibleToUser) continue
            result.add(node)
            if (depth < maxDepth && node.children.isNotEmpty()) {
                for (child in node.children) {
                    queue.addLast(child to (depth + 1))
                }
            }
        }
        return result
    }

    companion object {
        const val DEFAULT_MAX_DEPTH = 22
        const val DEFAULT_MAX_NODES = 750
    }
}

enum class EscapeStrategy {
    /** Attempt clicking one of [BlockDecision.preferredNavTargets], else GLOBAL_ACTION_BACK. */
    CLICK_NAV_THEN_BACK,
    /** Fire GLOBAL_ACTION_BACK first (e.g., returning to a DM thread), else click safe nav tab. */
    BACK_THEN_NAV,
    /** Fire GLOBAL_ACTION_BACK only (e.g., browser URL bar Shorts redirect). */
    BACK_ONLY,
    /** Fire GLOBAL_ACTION_BACK and escalate to GLOBAL_ACTION_HOME if still stuck. */
    BACK_THEN_HOME
}

enum class InstagramEscapeTarget(val label: String) {
    DIRECT_MESSAGES("Direct (DMs)"),
    SMART_DM_OR_LAST("Smart (DM / Last)"),
    HOME("Home Feed")
}

data class BlockDecision(
    val ruleId: String,
    val platform: String,
    val reason: String,
    val escapeStrategy: EscapeStrategy,
    val preferredNavTargets: List<String> = emptyList(),
    val confidenceScore: Int = 100,
    val matchedSignals: List<String> = emptyList()
)

data class CustomBlockRule(
    val id: String,
    val label: String,
    val packageName: String,
    val viewIdContains: String = "",
    val textOrDescContains: String = "",
    val requireSelected: Boolean = false,
    val escapeNavTarget: String = "Home",
    val enabled: Boolean = true
)

data class RuleConfig(
    val blockYouTubeShorts: Boolean = true,
    val blockYouTubeShortsShelf: Boolean = false,
    val extraYouTubePackages: Set<String> = emptySet(),
    val blockInstagramReels: Boolean = true,
    val blockInstagramExplore: Boolean = true,
    val blockInstagramStories: Boolean = false,
    val instagramEscapeTarget: InstagramEscapeTarget = InstagramEscapeTarget.DIRECT_MESSAGES,
    val blockBrowserShortsUrls: Boolean = true,
    val blockEmbeddedWebViews: Boolean = true,
    val extraBrowserPackages: Set<String> = emptySet(),
    val blockNewBrowsersWhileLocked: Boolean = true,
    val blockFacebookReels: Boolean = true,
    val blockSnapchatSpotlight: Boolean = true,
    val intentCheckEnabled: Boolean = false,
    val intentCheckPackages: Set<String> = setOf(
        "com.google.android.youtube",
        "com.instagram.android"
    ),
    val velocityGuardEnabled: Boolean = false,
    val singleReelLimitEnabled: Boolean = false,
    val frictionGradientEnabled: Boolean = true,
    val customRules: List<CustomBlockRule> = emptyList()
)

enum class TamperCategory {
    SELF_APP_INFO,
    UNINSTALL_DIALOG,
    ACCESSIBILITY_SETTINGS,
    DEVICE_ADMIN_SETTINGS,
    DATE_TIME_SETTINGS,
    DEVELOPER_OPTIONS,
    APP_CLONER
}

data class TamperGuardConfig(
    val guardAppInfo: Boolean = true,
    val guardUninstallDialog: Boolean = true,
    val guardAccessibility: Boolean = true,
    val guardDeviceAdmin: Boolean = true,
    val guardDateTime: Boolean = true,
    val guardDeveloperOptions: Boolean = false,
    val guardAppCloner: Boolean = false,
    val inspectAllWindows: Boolean = true
)

data class TamperDecision(
    val category: TamperCategory,
    val reason: String,
    val matchedPackage: String
)
