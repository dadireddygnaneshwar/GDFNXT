package com.focusscalpel.app.core

/**
 * Surgical multi-vector heuristic matcher that blocks short-form infinite-scroll
 * feeds while explicitly preserving productive safe zones (Search, Watch player,
 * Subscriptions, Playlists, DMs, Profile).
 */
class RuleMatcherEngine {

    /** Returns the active HashSet of packages to inspect on the Accessibility fast-path. */
    fun buildWatchedPackages(
        config: RuleConfig,
        tamperArmed: Boolean,
        tamperPackages: Set<String> = SettingsTamperDetector.MONITORED_PACKAGES
    ): HashSet<String> {
        val watched = HashSet<String>(32)
        if (config.blockYouTubeShorts || config.blockYouTubeShortsShelf) {
            watched.addAll(YOUTUBE_PACKAGES)
            watched.addAll(config.extraYouTubePackages.map { it.trim() }.filter { it.isNotEmpty() })
        }
        if (config.blockInstagramReels || config.blockInstagramExplore || config.blockInstagramStories) {
            watched.addAll(INSTAGRAM_PACKAGES)
        }
        if (config.blockBrowserShortsUrls) {
            watched.addAll(BROWSER_PACKAGES)
        }
        if (config.blockFacebookReels) {
            watched.addAll(FACEBOOK_PACKAGES)
        }
        if (config.blockSnapchatSpotlight) {
            watched.addAll(SNAPCHAT_PACKAGES)
        }
        if (config.intentCheckEnabled) {
            watched.addAll(config.intentCheckPackages.filter { it.isNotBlank() })
            watched.addAll(config.extraYouTubePackages.map { it.trim() }.filter { it.isNotEmpty() })
        }
        for (rule in config.customRules) {
            if (rule.enabled && rule.packageName.isNotBlank()) {
                watched.add(rule.packageName.trim())
            }
        }
        if (tamperArmed) {
            watched.addAll(tamperPackages)
        }
        return watched
    }

    /** Evaluates a visible window tree for surgical short-form feed matches. */
    fun evaluate(
        root: UiNodeSnapshot,
        config: RuleConfig,
        focusedPackage: String = root.packageName
    ): BlockDecision? {
        val pkg = focusedPackage.ifEmpty { root.packageName }
        if (pkg.isEmpty()) return null

        val nodes = root.flatten()
        if (nodes.isEmpty()) return null

        if ((config.blockYouTubeShorts || config.blockYouTubeShortsShelf) && isYouTubePackage(pkg, config)) {
            evaluateYouTube(nodes, config)?.let { return it }
        }
        if ((config.blockInstagramReels || config.blockInstagramExplore || config.blockInstagramStories) &&
            pkg in INSTAGRAM_PACKAGES
        ) {
            evaluateInstagram(nodes, config)?.let { return it }
        }
        if (config.blockBrowserShortsUrls && pkg in BROWSER_PACKAGES) {
            evaluateBrowser(nodes)?.let { return it }
        }
        if (config.blockFacebookReels && pkg in FACEBOOK_PACKAGES) {
            evaluateFacebook(nodes)?.let { return it }
        }
        if (config.blockSnapchatSpotlight && pkg in SNAPCHAT_PACKAGES) {
            evaluateSnapchat(nodes)?.let { return it }
        }
        if (config.customRules.isNotEmpty()) {
            evaluateCustomRules(pkg, nodes, config.customRules)?.let { return it }
        }
        return null
    }

    /**
     * Checks a clicked node inside YouTube when "Hide/Redirect Shorts Shelf taps" is enabled.
     * Prevents false positives during normal search browsing or long-form watch taps.
     */
    fun shouldBlockYouTubeClick(
        clickedNode: UiNodeSnapshot,
        config: RuleConfig
    ): BlockDecision? {
        if (!config.blockYouTubeShortsShelf) return null
        if (!isYouTubePackage(clickedNode.packageName, config)) return null

        val idLower = clickedNode.shortIdLower
        val descLower = clickedNode.contentDescription.lowercase()
        val textLower = clickedNode.text.lowercase()

        val looksLikeShortsId = YT_SHORTS_SHELF_ID_TOKENS.any { idLower.contains(it) }
        val looksLikeShortsThumb =
            descLower.contains("play short") ||
                descLower.contains("shorts video") ||
                (descLower.endsWith("- shorts") || descLower.contains("· shorts")) ||
                (textLower == "shorts" && clickedNode.isClickable)

        return if (looksLikeShortsId || looksLikeShortsThumb) {
            BlockDecision(
                ruleId = "yt_shorts_shelf_tap",
                platform = "YouTube",
                reason = "Shorts shelf tap blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = YOUTUBE_ESCAPE_TABS
            )
        } else {
            null
        }
    }

    fun isYouTubePackage(pkg: String, config: RuleConfig): Boolean {
        return pkg in YOUTUBE_PACKAGES || config.extraYouTubePackages.any { it.trim() == pkg }
    }

    private fun evaluateYouTube(
        nodes: List<UiNodeSnapshot>,
        config: RuleConfig
    ): BlockDecision? {
        if (!config.blockYouTubeShorts) return null

        var hasShortsContainerId = false
        var shortsTabSelected = false
        var hasRemixControl = false
        var hasDislikeControl = false
        var hasVerticalPager = false
        var hasLongFormWatchPlayer = false
        var hasActiveSearchEdit = false

        for (node in nodes) {
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            val cls = node.className.lowercase()

            if (YT_SHORTS_CONTAINER_IDS.any { id.contains(it) }) {
                hasShortsContainerId = true
            }

            if (node.isSelected && (text == "shorts" || desc == "shorts" || desc.startsWith("shorts,"))) {
                shortsTabSelected = true
            }

            if (text == "remix" || desc == "remix" || desc.startsWith("remix ")) {
                hasRemixControl = true
            }
            if (text == "dislike" || desc == "dislike" || desc.startsWith("dislike this")) {
                hasDislikeControl = true
            }

            val isPagerClass = cls.contains("viewpager") || cls.contains("recyclerview") || id.contains("pager")
            if (isPagerClass && node.isScrollable) {
                // Treat as vertical pager if bounds are portrait/tall or unspecified (unit tests may omit bounds).
                val hasBounds = node.width > 0 || node.height > 0
                if (!hasBounds || node.height >= node.width) {
                    hasVerticalPager = true
                }
            }

            if (id.contains("watch_player") || id.contains("player_view") || id.contains("watch_while_time_bar")) {
                hasLongFormWatchPlayer = true
            }
            if (id.contains("search_edit_text") && node.isFocused) {
                hasActiveSearchEdit = true
            }
        }

        // Vector 1: Explicit Shorts player container IDs always win (even over stale watch player nodes).
        if (hasShortsContainerId) {
            return BlockDecision(
                ruleId = "yt_shorts_container",
                platform = "YouTube",
                reason = "YouTube Shorts player blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = YOUTUBE_ESCAPE_TABS
            )
        }

        // Vector 2: Shorts bottom-nav tab is actively selected.
        if (shortsTabSelected) {
            return BlockDecision(
                ruleId = "yt_shorts_tab",
                platform = "YouTube",
                reason = "YouTube Shorts tab blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = YOUTUBE_ESCAPE_TABS
            )
        }

        // Vector 3: Structural heuristic (Remix + Dislike + vertical pager) only when NOT in long-form watch or active search.
        if (hasRemixControl && hasDislikeControl && hasVerticalPager && !hasLongFormWatchPlayer && !hasActiveSearchEdit) {
            return BlockDecision(
                ruleId = "yt_shorts_heuristic",
                platform = "YouTube",
                reason = "YouTube Shorts feed detected",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = YOUTUBE_ESCAPE_TABS
            )
        }

        return null
    }

    private fun evaluateInstagram(
        nodes: List<UiNodeSnapshot>,
        config: RuleConfig
    ): BlockDecision? {
        var inDirectSafeZone = false
        var hasFocusedSearchInput = false
        var hasClipsContainer = false
        var clipsTabSelected = false
        var exploreTabSelected = false
        var hasExploreGrid = false
        var hasStoriesViewer = false

        for (node in nodes) {
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            val cls = node.className.lowercase()

            // Safe zone: Direct Messages & chat composers
            if (IG_DIRECT_SAFE_IDS.any { id.contains(it) }) {
                inDirectSafeZone = true
            }

            // Safe zone: Actively typing/focused inside Search EditText
            val isEditText = node.isEditable || cls.contains("edittext")
            if (isEditText && (node.isFocused || id.contains("search"))) {
                if (node.isFocused) {
                    hasFocusedSearchInput = true
                }
            }

            // Reels vectors
            if (IG_REELS_CONTAINER_IDS.any { id.contains(it) }) {
                hasClipsContainer = true
            }
            if (node.isSelected && (id.contains("clips_tab") || text == "reels" || desc == "reels")) {
                clipsTabSelected = true
            }

            // Explore vectors
            if (node.isSelected && (id.contains("explore_tab") || id.contains("search_tab") ||
                    desc == "search and explore" || text == "explore")
            ) {
                exploreTabSelected = true
            }
            if (id.contains("explore_grid") || id.contains("discovery_grid")) {
                hasExploreGrid = true
            }

            // Optional Stories viewer (OFF by default)
            if (id.contains("reel_viewer_root")) {
                hasStoriesViewer = true
            }
        }

        // Preserve Direct Messages unconditionally when no full-screen Reels viewer overlays it.
        if (config.blockInstagramReels && (hasClipsContainer || (clipsTabSelected && !inDirectSafeZone))) {
            return BlockDecision(
                ruleId = "ig_reels",
                platform = "Instagram",
                reason = "Instagram Reels blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = INSTAGRAM_ESCAPE_TABS
            )
        }

        if (config.blockInstagramStories && hasStoriesViewer) {
            return BlockDecision(
                ruleId = "ig_stories",
                platform = "Instagram",
                reason = "Instagram Stories blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = INSTAGRAM_ESCAPE_TABS
            )
        }

        // Block Explore discovery grid ONLY when Search input is NOT focused and NOT in Direct Messages.
        if (config.blockInstagramExplore &&
            !hasFocusedSearchInput &&
            !inDirectSafeZone &&
            (exploreTabSelected || hasExploreGrid)
        ) {
            return BlockDecision(
                ruleId = "ig_explore",
                platform = "Instagram",
                reason = "Instagram Explore blocked (Search stays usable)",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = INSTAGRAM_ESCAPE_TABS
            )
        }

        return null
    }

    private fun evaluateBrowser(nodes: List<UiNodeSnapshot>): BlockDecision? {
        for (node in nodes) {
            val id = node.shortIdLower
            if (BROWSER_URL_BAR_IDS.none { id == it || id.endsWith(it) }) continue
            val candidateUrl = node.text.trim()
            if (candidateUrl.isEmpty()) continue
            if (isBlockedShortFormUrl(candidateUrl)) {
                return BlockDecision(
                    ruleId = "browser_short_url",
                    platform = "Browser",
                    reason = "Short-form URL blocked: ${summarizeUrl(candidateUrl)}",
                    escapeStrategy = EscapeStrategy.BACK_ONLY
                )
            }
        }
        return null
    }

    fun isBlockedShortFormUrl(rawUrl: String): Boolean {
        val normalized = rawUrl.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        // Explicitly allow normal long-form watch URLs.
        if (normalized.contains("youtube.com/watch") || normalized.contains("youtu.be/")) {
            return false
        }
        return BLOCKED_URL_PATTERNS.any { pattern -> pattern.containsMatchIn(normalized) }
    }

    private fun summarizeUrl(rawUrl: String): String {
        val clean = rawUrl.trim().removePrefix("https://").removePrefix("http://")
        return if (clean.length > 42) clean.take(42) + "…" else clean
    }

    private fun evaluateFacebook(nodes: List<UiNodeSnapshot>): BlockDecision? {
        var inSafeZone = false
        var hasReelsViewer = false
        var reelsTabSelected = false

        for (node in nodes) {
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()

            if (id.contains("marketplace") || id.contains("groups_tab") && node.isSelected ||
                id.contains("messenger") || text == "marketplace" && node.isSelected
            ) {
                inSafeZone = true
            }
            if (FB_REELS_IDS.any { id.contains(it) }) {
                hasReelsViewer = true
            }
            if (node.isSelected && (id.contains("reels_tab") || text == "reels" || desc == "reels")) {
                reelsTabSelected = true
            }
        }

        return if (hasReelsViewer || (reelsTabSelected && !inSafeZone)) {
            BlockDecision(
                ruleId = "fb_reels",
                platform = "Facebook",
                reason = "Facebook Reels blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = FACEBOOK_ESCAPE_TABS
            )
        } else {
            null
        }
    }

    private fun evaluateSnapchat(nodes: List<UiNodeSnapshot>): BlockDecision? {
        var hasSpotlightViewer = false
        var spotlightTabSelected = false

        for (node in nodes) {
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()

            if (id.contains("spotlight_view") || id.contains("spotlight_feed") || id.contains("spotlight_player")) {
                hasSpotlightViewer = true
            }
            if (node.isSelected && (id.contains("spotlight_tab") || text == "spotlight" || desc == "spotlight")) {
                spotlightTabSelected = true
            }
        }

        return if (hasSpotlightViewer || spotlightTabSelected) {
            BlockDecision(
                ruleId = "snap_spotlight",
                platform = "Snapchat",
                reason = "Snapchat Spotlight blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = SNAPCHAT_ESCAPE_TABS
            )
        } else {
            null
        }
    }

    private fun evaluateCustomRules(
        pkg: String,
        nodes: List<UiNodeSnapshot>,
        rules: List<CustomBlockRule>
    ): BlockDecision? {
        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.packageName.trim() != pkg) continue

            val idTarget = rule.viewIdContains.trim().lowercase()
            val textTarget = rule.textOrDescContains.trim().lowercase()
            if (idTarget.isEmpty() && textTarget.isEmpty()) continue

            val matched = nodes.any { node ->
                if (rule.requireSelected && !node.isSelected) return@any false
                val idOk = idTarget.isEmpty() ||
                    node.viewIdResourceName.lowercase().contains(idTarget) ||
                    node.shortIdLower.contains(idTarget)
                val textOk = textTarget.isEmpty() ||
                    node.text.lowercase().contains(textTarget) ||
                    node.contentDescription.lowercase().contains(textTarget)
                idOk && textOk
            }

            if (matched) {
                val navTargets = if (rule.escapeNavTarget.isNotBlank()) {
                    listOf(rule.escapeNavTarget.trim())
                } else {
                    emptyList()
                }
                return BlockDecision(
                    ruleId = "custom_${rule.id}",
                    platform = rule.label.ifBlank { pkg },
                    reason = "Custom rule '${rule.label}' triggered",
                    escapeStrategy = if (navTargets.isNotEmpty()) EscapeStrategy.CLICK_NAV_THEN_BACK else EscapeStrategy.BACK_ONLY,
                    preferredNavTargets = navTargets
                )
            }
        }
        return null
    }

    companion object {
        val YOUTUBE_PACKAGES: Set<String> = setOf("com.google.android.youtube")
        val INSTAGRAM_PACKAGES: Set<String> = setOf("com.instagram.android", "com.instagram.lite")
        val BROWSER_PACKAGES: Set<String> = setOf(
            "com.android.chrome",
            "com.brave.browser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.kiwibrowser.browser"
        )
        val FACEBOOK_PACKAGES: Set<String> = setOf("com.facebook.katana", "com.facebook.lite")
        val SNAPCHAT_PACKAGES: Set<String> = setOf("com.snapchat.android")

        val YOUTUBE_ESCAPE_TABS = listOf("Home", "Subscriptions")
        val INSTAGRAM_ESCAPE_TABS = listOf("Home", "Direct", "Profile")
        val FACEBOOK_ESCAPE_TABS = listOf("Home", "Marketplace", "Menu")
        val SNAPCHAT_ESCAPE_TABS = listOf("Chat", "Camera")

        private val YT_SHORTS_CONTAINER_IDS = listOf(
            "reel_recycler",
            "reel_watch_fragment",
            "reel_player_page_container",
            "shorts_player"
        )
        private val YT_SHORTS_SHELF_ID_TOKENS = listOf(
            "shorts_shelf",
            "reel_shelf",
            "shorts_lockup",
            "reel_item"
        )
        private val IG_REELS_CONTAINER_IDS = listOf(
            "clips_viewer_view_pager",
            "clips_viewer_root"
        )
        private val IG_DIRECT_SAFE_IDS = listOf(
            "direct_inbox",
            "direct_thread",
            "thread_list",
            "row_thread_composer",
            "message_composer"
        )
        private val BROWSER_URL_BAR_IDS = setOf(
            "url_bar",
            "mozac_browser_toolbar_url_view",
            "location_bar_edit_text"
        )
        private val FB_REELS_IDS = listOf(
            "fb_shorts_viewer",
            "reels_viewer",
            "reels_video_container"
        )
        private val BLOCKED_URL_PATTERNS = listOf(
            Regex("""^(?:m\.)?youtube\.com/shorts(?:/|$|\?)"""),
            Regex("""^(?:m\.)?instagram\.com/reels?(?:/|$|\?)"""),
            Regex("""^(?:m\.)?facebook\.com/reel(?:/|$|\?)""")
        )
    }
}
