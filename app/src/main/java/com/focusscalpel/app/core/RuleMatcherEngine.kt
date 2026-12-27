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
            watched.addAll(config.extraBrowserPackages.map { it.trim() }.filter { it.isNotEmpty() })
        }
        if (config.blockEmbeddedWebViews) {
            watched.addAll(EMBEDDED_WEBVIEW_HOSTS)
        }
        if (config.blockFacebookReels) {
            watched.addAll(FACEBOOK_PACKAGES)
        }
        if (config.blockSnapchatSpotlight) {
            watched.addAll(SNAPCHAT_PACKAGES)
        }
        if (config.velocityGuardEnabled) {
            watched.addAll(BehavioralGuards.DEFAULT_VELOCITY_PACKAGES)
        }
        if (config.singleReelLimitEnabled) {
            watched.addAll(BehavioralGuards.SAFE_MESSAGING_ORIGINS)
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

    /** Evaluates a visible window tree for surgical short-form feed matches using weighted scoring. */
    fun evaluate(
        root: UiNodeSnapshot,
        config: RuleConfig,
        focusedPackage: String = root.packageName,
        screenWidth: Int = root.width,
        screenHeight: Int = root.height,
        isKeyboardOpen: Boolean = false,
        lastSafeInstagramTab: InstagramSafeTab = InstagramSafeTab.UNKNOWN,
        preferDmEscape: Boolean = false
    ): BlockDecision? {
        val pkg = focusedPackage.ifEmpty { root.packageName }
        if (pkg.isEmpty()) return null

        val nodes = root.flatten()
        if (nodes.isEmpty()) return null

        val inferredW = if (screenWidth > 0) screenWidth else nodes.maxOfOrNull { it.boundsRight } ?: 0
        val inferredH = if (screenHeight > 0) screenHeight else nodes.maxOfOrNull { it.boundsBottom } ?: 0
        val isLandscapeMedia = inferredW > 0 && inferredH > 0 && inferredW > (inferredH * 1.15f)

        if ((config.blockYouTubeShorts || config.blockYouTubeShortsShelf) && isYouTubePackage(pkg, config)) {
            if (!isLandscapeMedia) {
                evaluateYouTube(nodes, config, inferredW, inferredH, isKeyboardOpen)?.let { return it }
            }
        }
        if ((config.blockInstagramReels || config.blockInstagramExplore || config.blockInstagramStories) &&
            pkg in INSTAGRAM_PACKAGES
        ) {
            evaluateInstagram(
                nodes = nodes,
                config = config,
                screenWidth = inferredW,
                screenHeight = inferredH,
                isKeyboardOpen = isKeyboardOpen,
                isLandscapeMedia = isLandscapeMedia,
                lastSafeInstagramTab = lastSafeInstagramTab,
                preferDmEscape = preferDmEscape
            )?.let { return it }
        }
        if (config.blockBrowserShortsUrls && isBrowserPackage(pkg, config)) {
            evaluateBrowser(nodes, allowGenericWebViewBar = false)?.let { return it }
        }
        if (config.blockEmbeddedWebViews && pkg in EMBEDDED_WEBVIEW_HOSTS) {
            evaluateBrowser(nodes, allowGenericWebViewBar = true)?.let { return it }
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

    fun resolveInstagramEscapeTargets(
        config: RuleConfig,
        lastSafeTab: InstagramSafeTab = InstagramSafeTab.UNKNOWN,
        preferDmEscape: Boolean = false
    ): List<String> = when (config.instagramEscapeTarget) {
        InstagramEscapeTarget.DIRECT_MESSAGES -> INSTAGRAM_ESCAPE_TABS_DM_FIRST
        InstagramEscapeTarget.HOME -> INSTAGRAM_ESCAPE_TABS_HOME_FIRST
        InstagramEscapeTarget.SMART_DM_OR_LAST -> {
            if (preferDmEscape || lastSafeTab == InstagramSafeTab.DIRECT) {
                INSTAGRAM_ESCAPE_TABS_DM_FIRST
            } else {
                INSTAGRAM_ESCAPE_TABS_HOME_FIRST
            }
        }
    }

    fun isBrowserPackage(pkg: String, config: RuleConfig): Boolean {
        return pkg in BROWSER_PACKAGES || config.extraBrowserPackages.any { it.trim() == pkg }
    }

    /**
     * Zero-frame instant pre-emption when the user taps the bottom-bar Reels, Shorts,
     * Facebook Reels, or Snapchat Spotlight tab directly.
     */
    fun shouldBlockBottomTabClick(
        clickedNode: UiNodeSnapshot,
        config: RuleConfig,
        screenHeight: Int = 0,
        lastSafeInstagramTab: InstagramSafeTab = InstagramSafeTab.UNKNOWN,
        preferDmEscape: Boolean = false
    ): BlockDecision? {
        val pkg = clickedNode.packageName
        if (pkg.isEmpty()) return null

        // When bounds and screenHeight are known, require the click to live in the bottom nav bar
        // (or top bar for Facebook's classic tab strip) so captions never trigger false positives.
        val hasGeometry = screenHeight > 0 && clickedNode.hasBounds
        val inBottomBar = !hasGeometry || clickedNode.centerY >= (screenHeight * 0.82f)
        val inTabStrip = !hasGeometry || inBottomBar || clickedNode.centerY <= (screenHeight * 0.22f)

        val id = clickedNode.shortIdLower
        val text = clickedNode.text.trim().lowercase()
        val desc = clickedNode.contentDescription.trim().lowercase()

        if (config.blockInstagramReels && pkg in INSTAGRAM_PACKAGES && inBottomBar) {
            val isReelsTab = id == "clips_tab" || id.endsWith("clips_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.REELS_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.REELS_LABELS)
            if (isReelsTab) {
                return BlockDecision(
                    ruleId = "ig_reels_tab_tap",
                    platform = "Instagram",
                    reason = "Instagram Reels tab blocked",
                    escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                    preferredNavTargets = resolveInstagramEscapeTargets(config, lastSafeInstagramTab, preferDmEscape),
                    confidenceScore = 95,
                    matchedSignals = listOf("ig_reels_tab_tap")
                )
            }
        }

        if (config.blockYouTubeShorts && isYouTubePackage(pkg, config) && inBottomBar) {
            val isShortsTab = id.contains("pivot_shorts") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.SHORTS_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.SHORTS_LABELS)
            if (isShortsTab) {
                return BlockDecision(
                    ruleId = "yt_shorts_tab_tap",
                    platform = "YouTube",
                    reason = "YouTube Shorts tab blocked",
                    escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                    preferredNavTargets = YOUTUBE_ESCAPE_TABS,
                    confidenceScore = 95,
                    matchedSignals = listOf("yt_shorts_tab_tap")
                )
            }
        }

        if (config.blockFacebookReels && pkg in FACEBOOK_PACKAGES && inTabStrip) {
            val isFbReelsTab = id.contains("reels_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.REELS_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.REELS_LABELS)
            if (isFbReelsTab) {
                return BlockDecision(
                    ruleId = "fb_reels_tab_tap",
                    platform = "Facebook",
                    reason = "Facebook Reels tab blocked",
                    escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                    preferredNavTargets = FACEBOOK_ESCAPE_TABS,
                    confidenceScore = 90,
                    matchedSignals = listOf("fb_reels_tab_tap")
                )
            }
        }

        if (config.blockSnapchatSpotlight && pkg in SNAPCHAT_PACKAGES && inBottomBar) {
            val isSpotlightTab = id.contains("spotlight_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.SPOTLIGHT_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.SPOTLIGHT_LABELS)
            if (isSpotlightTab) {
                return BlockDecision(
                    ruleId = "snap_spotlight_tab_tap",
                    platform = "Snapchat",
                    reason = "Snapchat Spotlight tab blocked",
                    escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                    preferredNavTargets = SNAPCHAT_ESCAPE_TABS,
                    confidenceScore = 90,
                    matchedSignals = listOf("snap_spotlight_tab_tap")
                )
            }
        }

        return null
    }

    /**
     * Geometry-verified bottom navigation bar escape resolver.
     * Matches per preferred target slot (ID first, then exact multi-language label) so
     * e.g. Direct/Messages with an obfuscated ID still beats Home's feed_tab when DM is preferred!
     * NEVER matches arbitrary substrings like "Profile picture of @user" or captions.
     */
    fun findSafeEscapeTarget(
        nodes: List<UiNodeSnapshot>,
        preferredTargets: List<String>,
        platform: String,
        screenWidth: Int,
        screenHeight: Int
    ): UiNodeSnapshot? {
        if (preferredTargets.isEmpty() || nodes.isEmpty()) return null

        val bottomBarNodes = nodes.filter { node ->
            isSafeBottomNavCandidate(node, screenWidth, screenHeight)
        }
        if (bottomBarNodes.isEmpty()) return null

        val plat = platform.lowercase()

        // Priority 1: Resolve each preferred target slot in order (resource ID, then exact/locale label).
        for (target in preferredTargets) {
            val targetLower = target.trim().lowercase()
            if (targetLower.isEmpty()) continue
            val slotIds = safeNavIdsForTarget(plat, targetLower)
            for (idToken in slotIds) {
                val idHit = bottomBarNodes.firstOrNull { node ->
                    !node.isSelected && (node.shortIdLower == idToken || node.shortIdLower.endsWith(idToken))
                }
                if (idHit != null) return idHit
            }
            val exactHit = bottomBarNodes.firstOrNull { node ->
                !node.isSelected &&
                    (isExactTabLabel(node.text.trim().lowercase(), targetLower) ||
                        isExactTabLabel(node.contentDescription.trim().lowercase(), targetLower))
            }
            if (exactHit != null) return exactHit

            val slotLocale = LocaleKeywords.expandPreferredTargets(listOf(targetLower))
            val localeHit = bottomBarNodes.firstOrNull { node ->
                !node.isSelected &&
                    (LocaleKeywords.matchesExactOrTab(node.text.trim().lowercase(), slotLocale) ||
                        LocaleKeywords.matchesExactOrTab(node.contentDescription.trim().lowercase(), slotLocale))
            }
            if (localeHit != null) return localeHit
        }

        // Priority 2: Fallback to any platform-known safe nav ID not yet matched.
        val fallbackIds = when (plat) {
            "instagram" -> if (preferredTargetKind(preferredTargets) == "direct") {
                IG_SAFE_NAV_IDS_DM_FIRST
            } else {
                IG_SAFE_NAV_IDS_HOME_FIRST
            }
            "youtube" -> YT_SAFE_NAV_IDS
            "facebook" -> FB_SAFE_NAV_IDS
            "snapchat" -> SNAP_SAFE_NAV_IDS
            else -> emptyList()
        }
        for (idToken in fallbackIds) {
            val hit = bottomBarNodes.firstOrNull { node ->
                !node.isSelected && (node.shortIdLower == idToken || node.shortIdLower.endsWith(idToken))
            }
            if (hit != null) return hit
        }

        return null
    }

    private fun safeNavIdsForTarget(platformLower: String, targetLower: String): List<String> = when (platformLower) {
        "instagram" -> when (targetLower) {
            "direct", "messages", "direct messages", "messaging" -> listOf("direct_tab")
            "home" -> listOf("feed_tab")
            else -> emptyList()
        }
        "youtube" -> when (targetLower) {
            "home" -> listOf("tab_home", "pivot_home")
            "subscriptions" -> listOf("tab_subscriptions", "pivot_subscriptions")
            else -> emptyList()
        }
        "facebook" -> when (targetLower) {
            "home" -> listOf("news_feed_tab")
            "marketplace" -> listOf("marketplace_tab")
            else -> emptyList()
        }
        "snapchat" -> when (targetLower) {
            "chat" -> listOf("chat_tab")
            "camera" -> listOf("camera_tab")
            else -> emptyList()
        }
        else -> emptyList()
    }

    fun isSafeBottomNavCandidate(
        node: UiNodeSnapshot,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (!node.isVisibleToUser) return false

        // Reject forbidden content tokens (creator avatars, captions, video actions, etc.)
        val combinedLabel = "${node.text} ${node.contentDescription}".lowercase()
        if (FORBIDDEN_NAV_LABEL_TOKENS.any { combinedLabel.contains(it) }) return false
        val idLower = node.shortIdLower
        if (FORBIDDEN_NAV_ID_TOKENS.any { idLower.contains(it) }) return false

        // Strict bottom-bar geometry check whenever real screen bounds are available.
        if (screenHeight > 0 && node.hasBounds) {
            val minTop = (screenHeight * 0.78f).toInt()
            val minCenterY = (screenHeight * 0.85f).toInt()
            val maxHeight = (screenHeight * 0.14f).toInt()
            if (node.boundsTop < minTop || node.centerY < minCenterY || node.height > maxHeight) {
                return false
            }
        }
        if (screenWidth > 0 && node.hasBounds) {
            val maxWidth = (screenWidth * 0.36f).toInt()
            if (node.width > maxWidth) return false
        }
        return true
    }

    private fun isExactTabLabel(normalized: String, targetLower: String): Boolean {
        if (normalized.isEmpty()) return false
        return normalized == targetLower ||
            normalized == "$targetLower tab" ||
            normalized.startsWith("$targetLower,") ||
            normalized.startsWith("$targetLower ·") ||
            normalized.startsWith("$targetLower (")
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
        config: RuleConfig,
        screenWidth: Int,
        screenHeight: Int,
        isKeyboardOpen: Boolean
    ): BlockDecision? {
        if (!config.blockYouTubeShorts) return null

        var hasShortsContainerId = false
        var shortsTabSelected = false
        var hasRemixControl = false
        var hasDislikeControl = false
        var hasSoundControl = false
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

            val inBottomBar = screenHeight <= 0 || !node.hasBounds || node.centerY >= (screenHeight * 0.82f)
            if (node.isSelected && inBottomBar &&
                (id.contains("pivot_shorts") ||
                    LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.SHORTS_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.SHORTS_LABELS))
            ) {
                shortsTabSelected = true
            }

            if (LocaleKeywords.containsAnyToken(text, LocaleKeywords.REMIX_TOKENS) ||
                LocaleKeywords.containsAnyToken(desc, LocaleKeywords.REMIX_TOKENS)
            ) {
                hasRemixControl = true
            }
            if (LocaleKeywords.containsAnyToken(text, LocaleKeywords.DISLIKE_TOKENS) ||
                LocaleKeywords.containsAnyToken(desc, LocaleKeywords.DISLIKE_TOKENS)
            ) {
                hasDislikeControl = true
            }
            if (LocaleKeywords.containsAnyToken(text, LocaleKeywords.SOUND_TOKENS) ||
                LocaleKeywords.containsAnyToken(desc, LocaleKeywords.SOUND_TOKENS)
            ) {
                hasSoundControl = true
            }

            val isPagerClass = cls.contains("viewpager") || cls.contains("recyclerview") || id.contains("pager")
            if (isPagerClass && node.isScrollable) {
                if (!node.hasBounds || node.height >= node.width) {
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

        // Weighted multi-signal confidence scorer (threshold = 60).
        var score = 0
        val signals = ArrayList<String>(6)

        if (hasShortsContainerId) {
            score += 90
            signals.add("shorts_container_id(+90)")
        }
        if (shortsTabSelected) {
            score += 75
            signals.add("shorts_tab_selected(+75)")
        }
        val actionHits = (if (hasRemixControl) 1 else 0) +
            (if (hasDislikeControl) 1 else 0) +
            (if (hasSoundControl) 1 else 0)
        if (actionHits >= 2) {
            score += 40
            signals.add("shorts_actions_${actionHits}(+40)")
        } else if (actionHits == 1) {
            score += 15
            signals.add("shorts_action_1(+15)")
        }
        if (hasVerticalPager) {
            score += 25
            signals.add("vertical_pager(+25)")
        }

        // Negative safe-zone weights (only override weak/heuristic matches, never explicit Shorts container/tab).
        if (hasLongFormWatchPlayer) {
            score -= 55
            signals.add("watch_player(-55)")
        }
        if (hasActiveSearchEdit || isKeyboardOpen) {
            score -= 60
            signals.add("search_or_keyboard(-60)")
        }

        // Explicit container ID overrides even stale watch player nodes when not actively typing.
        val triggered = (score >= WEIGHTED_BLOCK_THRESHOLD) ||
            (hasShortsContainerId && !hasActiveSearchEdit)

        if (!triggered) return null

        val ruleId = when {
            hasShortsContainerId -> "yt_shorts_container"
            shortsTabSelected -> "yt_shorts_tab"
            else -> "yt_shorts_heuristic"
        }
        return BlockDecision(
            ruleId = ruleId,
            platform = "YouTube",
            reason = if (hasShortsContainerId) "YouTube Shorts player blocked" else if (shortsTabSelected) "YouTube Shorts tab blocked" else "YouTube Shorts feed detected",
            escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
            preferredNavTargets = YOUTUBE_ESCAPE_TABS,
            confidenceScore = score.coerceAtLeast(WEIGHTED_BLOCK_THRESHOLD),
            matchedSignals = signals
        )
    }

    private fun evaluateInstagram(
        nodes: List<UiNodeSnapshot>,
        config: RuleConfig,
        screenWidth: Int,
        screenHeight: Int,
        isKeyboardOpen: Boolean,
        isLandscapeMedia: Boolean,
        lastSafeInstagramTab: InstagramSafeTab = InstagramSafeTab.UNKNOWN,
        preferDmEscape: Boolean = false
    ): BlockDecision? {
        var inDirectSafeZone = false
        var hasFocusedSearchInput = false
        var hasClipsContainer = false
        var clipsTabSelected = false
        var hasReelsTopHeader = false
        var hasFollowControl = false
        var hasHomeFeedHeader = false
        var exploreTabSelected = false
        var hasExploreGrid = false
        var hasStoriesViewer = false

        // Action-rail tracking for Reels using semantic desc/id/locale tokens
        val rightEdgeActionKinds = HashSet<String>(6)
        val rightEdgeActionYs = ArrayList<Int>(8)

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
            if (isEditText && node.isFocused) {
                hasFocusedSearchInput = true
            }

            // Home feed header safe indicator
            val inTopBar = screenHeight <= 0 || !node.hasBounds || node.centerY <= (screenHeight * 0.16f)
            if (inTopBar && (LocaleKeywords.containsAnyToken(text, LocaleKeywords.FOR_YOU_TOKENS) ||
                    desc == "instagram" || id.contains("title_logo"))
            ) {
                hasHomeFeedHeader = true
            }

            // Reels Vector 1: Explicit Reels container IDs
            if (IG_REELS_CONTAINER_IDS.any { id.contains(it) }) {
                hasClipsContainer = true
            }

            // Reels Vector 2: Layout-agnostic bottom-nav Reels tab selected (locale-aware)
            val inBottomBar = screenHeight <= 0 || !node.hasBounds || node.centerY >= (screenHeight * 0.82f)
            if (node.isSelected && inBottomBar &&
                (id.contains("clips_tab") ||
                    LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.REELS_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.REELS_LABELS))
            ) {
                clipsTabSelected = true
            }

            // Reels Vector 3: Top action bar header explicitly reads "Reels" (locale-aware)
            if (inTopBar && (id.contains("action_bar_title") || id.contains("clips_header") || id.contains("title_view")) &&
                (LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.REELS_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.REELS_LABELS))
            ) {
                hasReelsTopHeader = true
            }

            // Reels Vector 4: Vertical right-edge semantic action rail (Like / Comment / Repost / Share / Save / Audio)
            if (LocaleKeywords.containsAnyToken(text, LocaleKeywords.FOLLOW_TOKENS) ||
                LocaleKeywords.containsAnyToken(desc, LocaleKeywords.FOLLOW_TOKENS)
            ) {
                hasFollowControl = true
            }
            if (screenWidth > 0 && screenHeight > 0 && node.hasBounds) {
                val onRightEdge = node.boundsLeft >= (screenWidth * 0.70f)
                val inVideoBody = node.centerY in (screenHeight * 0.28f).toInt()..(screenHeight * 0.88f).toInt()
                if (onRightEdge && inVideoBody) {
                    val actionKind = classifyReelRailAction(text, desc, id)
                    if (actionKind != null) {
                        rightEdgeActionKinds.add(actionKind)
                        rightEdgeActionYs.add(node.centerY)
                    }
                }
            }

            // Explore vectors (locale-aware)
            if (node.isSelected && inBottomBar &&
                (id.contains("explore_tab") || id.contains("search_tab") ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.EXPLORE_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.EXPLORE_LABELS))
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

        // Confirm the right-edge semantic actions are stacked VERTICALLY (Reels rail), not horizontal Home feed row.
        val hasVerticalActionRail = if (rightEdgeActionKinds.size >= 3 && rightEdgeActionYs.size >= 3 && screenHeight > 0) {
            val minY = rightEdgeActionYs.minOrNull() ?: 0
            val maxY = rightEdgeActionYs.maxOrNull() ?: 0
            (maxY - minY) >= (screenHeight * 0.12f)
        } else {
            false
        }

        val escapeTargets = resolveInstagramEscapeTargets(config, lastSafeInstagramTab, preferDmEscape)

        // Weighted multi-signal Reels scoring (threshold = 60).
        if (config.blockInstagramReels && !isLandscapeMedia) {
            var score = 0
            val signals = ArrayList<String>(6)
            if (hasClipsContainer) {
                score += 95
                signals.add("clips_container(+95)")
            }
            if (clipsTabSelected) {
                score += 70
                signals.add("clips_tab_selected(+70)")
            }
            if (hasReelsTopHeader) {
                score += 65
                signals.add("reels_top_header(+65)")
            }
            if (hasVerticalActionRail) {
                score += 45
                signals.add("vertical_action_rail_${rightEdgeActionKinds.size}(+45)")
            }
            if (hasFollowControl && hasVerticalActionRail) {
                score += 25
                signals.add("follow_with_rail(+25)")
            }
            if (hasHomeFeedHeader && !hasClipsContainer && !clipsTabSelected && !hasReelsTopHeader) {
                score -= 40
                signals.add("home_feed_header(-40)")
            }
            if (inDirectSafeZone && !hasClipsContainer) {
                score -= 70
                signals.add("direct_messages_safe(-70)")
            }
            if ((hasFocusedSearchInput || isKeyboardOpen) && !hasClipsContainer) {
                score -= 60
                signals.add("search_or_keyboard(-60)")
            }

            if (score >= WEIGHTED_BLOCK_THRESHOLD) {
                return BlockDecision(
                    ruleId = when {
                        hasClipsContainer -> "ig_reels_container"
                        clipsTabSelected -> "ig_reels_tab"
                        hasReelsTopHeader -> "ig_reels_header"
                        else -> "ig_reels_rail_heuristic"
                    },
                    platform = "Instagram",
                    reason = "Instagram Reels blocked",
                    escapeStrategy = if (preferDmEscape) EscapeStrategy.BACK_THEN_NAV else EscapeStrategy.CLICK_NAV_THEN_BACK,
                    preferredNavTargets = escapeTargets,
                    confidenceScore = score,
                    matchedSignals = signals
                )
            }
        }

        if (config.blockInstagramStories && hasStoriesViewer) {
            return BlockDecision(
                ruleId = "ig_stories",
                platform = "Instagram",
                reason = "Instagram Stories blocked",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = escapeTargets,
                confidenceScore = 80,
                matchedSignals = listOf("reel_viewer_root(+80)")
            )
        }

        // Block Explore discovery grid ONLY when Search input is NOT focused, keyboard is NOT open, and NOT in DMs.
        if (config.blockInstagramExplore &&
            !hasFocusedSearchInput &&
            !isKeyboardOpen &&
            !inDirectSafeZone &&
            (exploreTabSelected || hasExploreGrid)
        ) {
            val expScore = (if (exploreTabSelected) 50 else 0) + (if (hasExploreGrid) 45 else 0)
            return BlockDecision(
                ruleId = "ig_explore",
                platform = "Instagram",
                reason = "Instagram Explore blocked (Search stays usable)",
                escapeStrategy = EscapeStrategy.CLICK_NAV_THEN_BACK,
                preferredNavTargets = escapeTargets,
                confidenceScore = expScore.coerceAtLeast(60),
                matchedSignals = listOfNotNull(
                    if (exploreTabSelected) "explore_tab(+50)" else null,
                    if (hasExploreGrid) "explore_grid(+45)" else null
                )
            )
        }

        return null
    }

    /** True when Instagram is showing DMs/threads safely (and NOT an active Reels viewer or selected Reels tab). */
    fun isInstagramDirectScreen(nodes: List<UiNodeSnapshot>, screenHeight: Int = 0): Boolean {
        var hasDirectIndicator = false
        for (node in nodes) {
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            if (IG_REELS_CONTAINER_IDS.any { id.contains(it) }) return false
            val inBottomBar = screenHeight <= 0 || !node.hasBounds || node.centerY >= (screenHeight * 0.82f)
            if (node.isSelected && inBottomBar &&
                (id.contains("clips_tab") ||
                    LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.REELS_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.REELS_LABELS))
            ) {
                return false
            }
            if (IG_DIRECT_SAFE_IDS.any { id.contains(it) }) {
                hasDirectIndicator = true
            }
            if (node.isSelected && inBottomBar &&
                (id.contains("direct_tab") ||
                    LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.DIRECT_LABELS) ||
                    LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.DIRECT_LABELS))
            ) {
                hasDirectIndicator = true
            }
        }
        return hasDirectIndicator
    }

    /** Detects which safe bottom-nav tab is currently selected inside Instagram. */
    fun detectInstagramSafeTab(nodes: List<UiNodeSnapshot>, screenHeight: Int = 0): InstagramSafeTab {
        for (node in nodes) {
            if (!node.isSelected) continue
            val inBottomBar = screenHeight <= 0 || !node.hasBounds || node.centerY >= (screenHeight * 0.82f)
            if (!inBottomBar) continue
            val id = node.shortIdLower
            val text = node.text.trim().lowercase()
            val desc = node.contentDescription.trim().lowercase()
            if (id.contains("direct_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.DIRECT_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.DIRECT_LABELS)
            ) {
                return InstagramSafeTab.DIRECT
            }
            if (id.contains("feed_tab") ||
                LocaleKeywords.matchesExactOrTab(text, LocaleKeywords.HOME_LABELS) ||
                LocaleKeywords.matchesExactOrTab(desc, LocaleKeywords.HOME_LABELS)
            ) {
                return InstagramSafeTab.HOME
            }
        }
        return InstagramSafeTab.UNKNOWN
    }

    /**
     * Extracts a stable Reel/Short identity tag (`creator:<norm>` or `audio:<norm>`) so the
     * 1-Reel Limit detects swiping to Reel #2 even when ViewPager2 omits fromIndex/toIndex.
     */
    fun extractReelSignature(nodes: List<UiNodeSnapshot>): String {
        var creatorCandidate = ""
        var audioCandidate = ""
        for (node in nodes) {
            val id = node.shortIdLower
            val desc = node.contentDescription.trim()
            val text = node.text.trim()
            val descLow = desc.lowercase()

            if (creatorCandidate.isEmpty()) {
                val fromAvatar = when {
                    descLow.startsWith("profile picture of ") -> desc.substring(19).trim()
                    descLow.startsWith("reel by ") -> desc.substring(8).trim()
                    else -> ""
                }
                val fromId = if (
                    id.contains("clips_author_username") ||
                    id.contains("reel_author") ||
                    id.contains("channel_name") ||
                    id.endsWith("author_username") ||
                    id.endsWith("username")
                ) {
                    text.ifBlank { desc }
                } else {
                    ""
                }
                val fromHandle = if (text.startsWith("@") && text.length in 3..36 && !text.contains(" ")) {
                    text
                } else {
                    ""
                }
                val raw = fromAvatar.ifBlank { fromId }.ifBlank { fromHandle }
                val norm = normalizeSignatureToken(raw)
                if (norm.length >= 2) {
                    creatorCandidate = norm
                }
            }

            if (audioCandidate.isEmpty() &&
                (id.contains("music_label") || id.contains("audio_title") ||
                    descLow.startsWith("original audio") || descLow.startsWith("audio:"))
            ) {
                val norm = normalizeSignatureToken(text.ifBlank { desc })
                if (norm.length >= 4) {
                    audioCandidate = norm
                }
            }
        }
        return when {
            creatorCandidate.isNotEmpty() -> "creator:$creatorCandidate"
            audioCandidate.isNotEmpty() -> "audio:$audioCandidate"
            else -> ""
        }
    }

    private fun normalizeSignatureToken(raw: String): String {
        return raw.trim()
            .lowercase()
            .removePrefix("@")
            .replace(Regex("[^a-z0-9._]"), "")
            .take(40)
    }

    private fun classifyReelRailAction(text: String, desc: String, id: String): String? {
        return when {
            LocaleKeywords.containsAnyToken(desc, LocaleKeywords.LIKE_TOKENS) || id.contains("like_button") -> "like"
            LocaleKeywords.containsAnyToken(desc, LocaleKeywords.COMMENT_TOKENS) || id.contains("comment_button") -> "comment"
            LocaleKeywords.containsAnyToken(desc, LocaleKeywords.REPOST_TOKENS) || id.contains("repost") -> "repost"
            LocaleKeywords.containsAnyToken(desc, LocaleKeywords.SHARE_TOKENS) ||
                id.contains("direct_share") || id.contains("share_button") -> "share"
            LocaleKeywords.containsAnyToken(desc, LocaleKeywords.SAVE_TOKENS) || id.contains("save_button") -> "save"
            desc.contains("more") || LocaleKeywords.containsAnyToken(desc, LocaleKeywords.SOUND_TOKENS) ||
                id.contains("clips_author_more") -> "more"
            text.isNotEmpty() && text.all { it.isDigit() || it == '.' || it == ',' || it == 'k' || it == 'm' } -> null
            else -> null
        }
    }

    private fun evaluateBrowser(
        nodes: List<UiNodeSnapshot>,
        allowGenericWebViewBar: Boolean
    ): BlockDecision? {
        for (node in nodes) {
            val id = node.shortIdLower
            val matchesBrowserBar = BROWSER_URL_BAR_IDS.any { id == it || id.endsWith(it) }
            val matchesEmbeddedBar = allowGenericWebViewBar && EMBEDDED_WEBVIEW_BAR_IDS.any { id.contains(it) }
            if (!matchesBrowserBar && !matchesEmbeddedBar) continue
            val candidateUrl = node.text.trim()
            if (candidateUrl.isEmpty()) continue
            if (isBlockedShortFormUrl(candidateUrl)) {
                return BlockDecision(
                    ruleId = if (allowGenericWebViewBar) "embedded_webview_short_url" else "browser_short_url",
                    platform = if (allowGenericWebViewBar) "In-App WebView" else "Browser",
                    reason = "Short-form URL blocked: ${summarizeUrl(candidateUrl)}",
                    escapeStrategy = EscapeStrategy.BACK_ONLY,
                    confidenceScore = 100,
                    matchedSignals = listOf("url_bar_match(+100)")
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
        // Check redirect wrappers (e.g., youtube.com/redirect?q=...shorts...)
        if (normalized.contains("/redirect") &&
            (normalized.contains("shorts") || normalized.contains("instagram.com%2freel") || normalized.contains("facebook.com%2freel"))
        ) {
            return true
        }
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
        private const val WEIGHTED_BLOCK_THRESHOLD = 60

        val YOUTUBE_PACKAGES: Set<String> = setOf("com.google.android.youtube")
        val INSTAGRAM_PACKAGES: Set<String> = setOf("com.instagram.android", "com.instagram.lite")
        val BROWSER_PACKAGES: Set<String> = setOf(
            "com.android.chrome",
            "com.brave.browser",
            "org.mozilla.firefox",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.kiwibrowser.browser",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.duckduckgo.mobile.android"
        )
        val EMBEDDED_WEBVIEW_HOSTS: Set<String> = setOf(
            "com.reddit.frontpage",
            "org.telegram.messenger",
            "com.discord",
            "com.google.android.gm",
            "com.whatsapp",
            "com.whatsapp.w4b"
        )
        val FACEBOOK_PACKAGES: Set<String> = setOf("com.facebook.katana", "com.facebook.lite")
        val SNAPCHAT_PACKAGES: Set<String> = setOf("com.snapchat.android")

        val YOUTUBE_ESCAPE_TABS = listOf("Home", "Subscriptions")
        // Intentionally NEVER use generic "Profile" fallback that can click creator avatars.
        val INSTAGRAM_ESCAPE_TABS_DM_FIRST = listOf("Direct", "Messages", "Home")
        val INSTAGRAM_ESCAPE_TABS_HOME_FIRST = listOf("Home", "Direct", "Messages")
        val INSTAGRAM_ESCAPE_TABS = INSTAGRAM_ESCAPE_TABS_DM_FIRST
        val FACEBOOK_ESCAPE_TABS = listOf("Home", "Marketplace", "Menu")
        val SNAPCHAT_ESCAPE_TABS = listOf("Chat", "Camera")

        fun preferredTargetKind(preferredTargets: List<String>): String {
            val first = preferredTargets.firstOrNull()?.trim()?.lowercase().orEmpty()
            return when (first) {
                "direct", "messages", "direct messages", "messaging" -> "direct"
                "home" -> "home"
                else -> first.ifEmpty { "home" }
            }
        }

        private val IG_SAFE_NAV_IDS_DM_FIRST = listOf("direct_tab", "feed_tab")
        private val IG_SAFE_NAV_IDS_HOME_FIRST = listOf("feed_tab", "direct_tab")
        private val YT_SAFE_NAV_IDS = listOf("tab_home", "tab_subscriptions", "pivot_home", "pivot_subscriptions")
        private val FB_SAFE_NAV_IDS = listOf("news_feed_tab", "marketplace_tab")
        private val SNAP_SAFE_NAV_IDS = listOf("chat_tab", "camera_tab")

        private val FORBIDDEN_NAV_LABEL_TOKENS = listOf(
            "picture", "photo", "avatar", "profile pic", "video", "reel", "short",
            "story", "caption", "follow", "subscribe", "channel", "like", "comment",
            "share", "send", "repost", "save", "bookmark", "audio", "music", "remix",
            "zoom", "view ", "@", "by ", "more", "creator"
        )
        private val FORBIDDEN_NAV_ID_TOKENS = listOf(
            "avatar", "photo", "picture", "profile_pic", "author", "username",
            "caption", "channel", "follow", "subscribe", "clips_viewer", "reel_viewer"
        )

        private val YT_SHORTS_CONTAINER_IDS = listOf(
            "reel_recycler",
            "reel_watch_fragment",
            "reel_player_page_container",
            "shorts_player",
            "reel_player_overlay",
            "shorts_container",
            "reel_player_underlay"
        )
        private val YT_SHORTS_SHELF_ID_TOKENS = listOf(
            "shorts_shelf",
            "reel_shelf",
            "shorts_lockup",
            "reel_item"
        )
        private val IG_REELS_CONTAINER_IDS = listOf(
            "clips_viewer_view_pager",
            "clips_viewer_root",
            "clips_viewer",
            "clips_video_container",
            "clips_swipe_refresh_container",
            "clips_viewer_media_info",
            "reel_player"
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
            "location_bar_edit_text",
            "addressbar_url",
            "omnibox_text_field"
        )
        private val EMBEDDED_WEBVIEW_BAR_IDS = setOf(
            "url_bar",
            "location_bar",
            "toolbar_subtitle",
            "action_bar_subtitle",
            "browser_url",
            "custom_tab_url"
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
