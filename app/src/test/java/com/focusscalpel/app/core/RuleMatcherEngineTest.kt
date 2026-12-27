package com.focusscalpel.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleMatcherEngineTest {

    private val engine = RuleMatcherEngine()
    private val defaultConfig = RuleConfig()

    @Test
    fun `youtube shorts container id is blocked with smart escape`() {
        val root = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    viewIdResourceName = "com.google.android.youtube:id/reel_player_page_container"
                )
            )
        )
        val decision = engine.evaluate(root, defaultConfig)
        assertNotNull(decision)
        assertEquals("YouTube", decision?.platform)
        assertEquals(EscapeStrategy.CLICK_NAV_THEN_BACK, decision?.escapeStrategy)
        assertEquals(listOf("Home", "Subscriptions"), decision?.preferredNavTargets)
    }

    @Test
    fun `youtube shorts tab selected is blocked`() {
        val root = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    contentDescription = "Shorts",
                    isSelected = true
                )
            )
        )
        val decision = engine.evaluate(root, defaultConfig)
        assertNotNull(decision)
        assertEquals("yt_shorts_tab", decision?.ruleId)
    }

    @Test
    fun `youtube structural heuristic blocks remix plus dislike vertical pager`() {
        val root = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    isScrollable = true,
                    boundsLeft = 0, boundsTop = 0, boundsRight = 1080, boundsBottom = 2200
                ),
                UiNodeSnapshot(packageName = "com.google.android.youtube", contentDescription = "Remix"),
                UiNodeSnapshot(packageName = "com.google.android.youtube", contentDescription = "Dislike this video")
            )
        )
        val decision = engine.evaluate(root, defaultConfig)
        assertNotNull(decision)
        assertEquals("yt_shorts_heuristic", decision?.ruleId)
    }

    @Test
    fun `youtube long form watch player and search remain allowed`() {
        val watchRoot = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    viewIdResourceName = "com.google.android.youtube:id/watch_player"
                ),
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    contentDescription = "Shorts",
                    isSelected = false
                ),
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    contentDescription = "Remix"
                ),
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    contentDescription = "Dislike"
                ),
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    className = "androidx.recyclerview.widget.RecyclerView",
                    isScrollable = true,
                    boundsLeft = 0, boundsTop = 600, boundsRight = 1080, boundsBottom = 2200
                )
            )
        )
        assertNull(engine.evaluate(watchRoot, defaultConfig))

        val searchRoot = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.google.android.youtube",
                    viewIdResourceName = "com.google.android.youtube:id/search_edit_text",
                    text = "MIT linear algebra lecture",
                    isFocused = true,
                    isEditable = true
                )
            )
        )
        assertNull(engine.evaluate(searchRoot, defaultConfig))
    }

    @Test
    fun `youtube patched revanced package is matched when configured`() {
        val cfg = defaultConfig.copy(extraYouTubePackages = setOf("app.revanced.android.youtube"))
        val root = UiNodeSnapshot(
            packageName = "app.revanced.android.youtube",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "app.revanced.android.youtube",
                    viewIdResourceName = "app.revanced.android.youtube:id/reel_recycler"
                )
            )
        )
        assertNotNull(engine.evaluate(root, cfg))
    }

    @Test
    fun `youtube shorts shelf tap blocks only when toggle enabled and thumbnail is shorts`() {
        val shortThumb = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            viewIdResourceName = "com.google.android.youtube:id/shorts_lockup",
            contentDescription = "Cool trick - play Short",
            isClickable = true
        )
        val normalVideo = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            viewIdResourceName = "com.google.android.youtube:id/video_info_view",
            contentDescription = "Stanford CS106A Lecture 1",
            isClickable = true
        )
        assertNull(engine.shouldBlockYouTubeClick(shortThumb, defaultConfig))
        val armed = defaultConfig.copy(blockYouTubeShortsShelf = true)
        assertNotNull(engine.shouldBlockYouTubeClick(shortThumb, armed))
        assertNull(engine.shouldBlockYouTubeClick(normalVideo, armed))
    }

    @Test
    fun `instagram reels blocked and direct messages preserved`() {
        val reelsRoot = UiNodeSnapshot(
            packageName = "com.instagram.android",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/clips_viewer_view_pager"
                )
            )
        )
        val decision = engine.evaluate(reelsRoot, defaultConfig)
        assertNotNull(decision)
        assertEquals("ig_reels_container", decision?.ruleId)
        assertEquals(listOf("Direct", "Messages", "Home"), decision?.preferredNavTargets)

        val dmRoot = UiNodeSnapshot(
            packageName = "com.instagram.android",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/direct_inbox"
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/message_composer",
                    isEditable = true
                )
            )
        )
        assertNull(engine.evaluate(dmRoot, defaultConfig))
    }

    @Test
    fun `instagram explore blocked when unfocused but allowed when typing in search`() {
        val exploreGrid = UiNodeSnapshot(
            packageName = "com.instagram.android",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/explore_tab",
                    isSelected = true
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/action_bar_search_edit_text",
                    className = "android.widget.EditText",
                    isEditable = true,
                    isFocused = false
                )
            )
        )
        assertNotNull(engine.evaluate(exploreGrid, defaultConfig))

        val typingSearch = UiNodeSnapshot(
            packageName = "com.instagram.android",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/explore_tab",
                    isSelected = true
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/action_bar_search_edit_text",
                    className = "android.widget.EditText",
                    isEditable = true,
                    isFocused = true
                )
            )
        )
        assertNull(engine.evaluate(typingSearch, defaultConfig))
    }

    @Test
    fun `instagram stories toggle defaults off`() {
        val storyRoot = UiNodeSnapshot(
            packageName = "com.instagram.android",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/reel_viewer_root"
                )
            )
        )
        assertNull(engine.evaluate(storyRoot, defaultConfig))
        assertNotNull(engine.evaluate(storyRoot, defaultConfig.copy(blockInstagramStories = true)))
    }

    @Test
    fun `browser url bar blocks shorts and reels while allowing watch videos`() {
        fun browserNode(pkg: String, id: String, url: String) = UiNodeSnapshot(
            packageName = pkg,
            children = listOf(
                UiNodeSnapshot(packageName = pkg, viewIdResourceName = "$pkg:id/$id", text = url)
            )
        )
        assertNotNull(engine.evaluate(browserNode("com.android.chrome", "url_bar", "https://m.youtube.com/shorts/abc123"), defaultConfig))
        assertNotNull(engine.evaluate(browserNode("org.mozilla.firefox", "mozac_browser_toolbar_url_view", "https://www.instagram.com/reel/xyz/"), defaultConfig))
        assertNotNull(engine.evaluate(browserNode("com.brave.browser", "location_bar_edit_text", "https://www.facebook.com/reel/999"), defaultConfig))
        assertNull(engine.evaluate(browserNode("com.android.chrome", "url_bar", "https://www.youtube.com/watch?v=dQw4w9WgXcQ"), defaultConfig))

        // Text outside URL bar must NOT trigger browser URL block.
        val bodyTextOnly = UiNodeSnapshot(
            packageName = "com.android.chrome",
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.android.chrome",
                    viewIdResourceName = "com.android.chrome:id/url_bar",
                    text = "https://example.com/article"
                ),
                UiNodeSnapshot(
                    packageName = "com.android.chrome",
                    text = "See youtube.com/shorts/xyz"
                )
            )
        )
        assertNull(engine.evaluate(bodyTextOnly, defaultConfig))
    }

    @Test
    fun `facebook reels and snapchat spotlight blocked while safe zones stay open`() {
        val fbReels = UiNodeSnapshot(
            packageName = "com.facebook.katana",
            children = listOf(
                UiNodeSnapshot(packageName = "com.facebook.katana", viewIdResourceName = "com.facebook.katana:id/fb_shorts_viewer")
            )
        )
        assertNotNull(engine.evaluate(fbReels, defaultConfig))

        val fbMarketplace = UiNodeSnapshot(
            packageName = "com.facebook.katana",
            children = listOf(
                UiNodeSnapshot(packageName = "com.facebook.katana", viewIdResourceName = "com.facebook.katana:id/marketplace_tab", isSelected = true)
            )
        )
        assertNull(engine.evaluate(fbMarketplace, defaultConfig))

        val snapSpotlight = UiNodeSnapshot(
            packageName = "com.snapchat.android",
            children = listOf(
                UiNodeSnapshot(packageName = "com.snapchat.android", contentDescription = "Spotlight", isSelected = true)
            )
        )
        assertNotNull(engine.evaluate(snapSpotlight, defaultConfig))

        val snapChat = UiNodeSnapshot(
            packageName = "com.snapchat.android",
            children = listOf(
                UiNodeSnapshot(packageName = "com.snapchat.android", contentDescription = "Chat", isSelected = true)
            )
        )
        assertNull(engine.evaluate(snapChat, defaultConfig))
    }

    @Test
    fun `custom rule and watched packages set behave accurately`() {
        val custom = CustomBlockRule(
            id = "r1",
            label = "Reddit Popular",
            packageName = "com.reddit.frontpage",
            textOrDescContains = "Popular",
            requireSelected = true,
            escapeNavTarget = "Home",
            enabled = true
        )
        val cfg = defaultConfig.copy(customRules = listOf(custom))
        val unarmedSet = engine.buildWatchedPackages(cfg, tamperArmed = false)
        assertTrue("com.reddit.frontpage" in unarmedSet)
        assertFalse("com.android.settings" in unarmedSet)

        val armedSet = engine.buildWatchedPackages(cfg, tamperArmed = true)
        assertTrue("com.android.settings" in armedSet)

        val matched = UiNodeSnapshot(
            packageName = "com.reddit.frontpage",
            children = listOf(
                UiNodeSnapshot(packageName = "com.reddit.frontpage", text = "Popular", isSelected = true)
            )
        )
        assertNotNull(engine.evaluate(matched, cfg))

        val notSelected = UiNodeSnapshot(
            packageName = "com.reddit.frontpage",
            children = listOf(
                UiNodeSnapshot(packageName = "com.reddit.frontpage", text = "Popular", isSelected = false)
            )
        )
        assertNull(engine.evaluate(notSelected, cfg))
    }

    @Test
    fun `instagram obfuscated reel action rail blocked and never clicks creator avatar or caption`() {
        val screenW = 1080
        val screenH = 2400

        // Mirrors the real user screenshot: obfuscated/empty IDs, vertical right-edge action rail,
        // creator avatar ("Profile picture of pookieland.fx"), caption containing "Home",
        // and new 2025/2026 bottom bar [Home, Reels(selected), Messages, Search, Profile].
        val root = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = screenW, boundsBottom = screenH,
            children = listOf(
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    viewIdResourceName = "com.instagram.android:id/action_bar_title_view",
                    text = "Reels",
                    boundsLeft = 40, boundsTop = 100, boundsRight = 320, boundsBottom = 180
                ),
                // Right-edge vertical Reel action rail (Like, Comment, Repost, Share, Save)
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Like", boundsLeft = 920, boundsTop = 980, boundsRight = 1060, boundsBottom = 1080),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Comment", boundsLeft = 920, boundsTop = 1220, boundsRight = 1060, boundsBottom = 1320),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Repost", boundsLeft = 920, boundsTop = 1440, boundsRight = 1060, boundsBottom = 1540),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Share", boundsLeft = 920, boundsTop = 1660, boundsRight = 1060, boundsBottom = 1760),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Save", boundsLeft = 920, boundsTop = 1880, boundsRight = 1060, boundsBottom = 1980),
                // Dangerous lookalike nodes inside the Reel player that previously hijacked escape!
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Profile picture of pookieland.fx",
                    isClickable = true,
                    boundsLeft = 40, boundsTop = 1920, boundsRight = 160, boundsBottom = 2040
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    text = "Follow",
                    isClickable = true,
                    boundsLeft = 420, boundsTop = 1940, boundsRight = 620, boundsBottom = 2020
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    text = "Home is where the heart is",
                    isClickable = true,
                    boundsLeft = 40, boundsTop = 2060, boundsRight = 760, boundsBottom = 2130
                ),
                // Real bottom navigation bar (2025/2026 layout: Home, Reels[selected], Messages, Search, Profile)
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Home",
                    isSelected = false,
                    isClickable = true,
                    boundsLeft = 0, boundsTop = 2220, boundsRight = 216, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Reels",
                    isSelected = true,
                    isClickable = true,
                    boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Messages",
                    isSelected = false,
                    isClickable = true,
                    boundsLeft = 432, boundsTop = 2220, boundsRight = 648, boundsBottom = 2380
                ),
                UiNodeSnapshot(
                    packageName = "com.instagram.android",
                    contentDescription = "Profile",
                    isSelected = false,
                    isClickable = true,
                    boundsLeft = 864, boundsTop = 2220, boundsRight = 1080, boundsBottom = 2380
                )
            )
        )

        val decision = engine.evaluate(root, defaultConfig, screenWidth = screenW, screenHeight = screenH)
        assertNotNull(decision)
        assertEquals("Instagram", decision?.platform)

        // Safe escape MUST select Messages tab by default (NEVER the creator avatar or caption)!
        val chosen = engine.findSafeEscapeTarget(
            nodes = root.flatten(),
            preferredTargets = decision!!.preferredNavTargets,
            platform = decision.platform,
            screenWidth = screenW,
            screenHeight = screenH
        )
        assertNotNull(chosen)
        assertEquals("Messages", chosen?.contentDescription)
        assertEquals(432, chosen?.boundsLeft)
        assertEquals(2220, chosen?.boundsTop)

        // When user explicitly picks Home Feed escape, it selects Home tab (0, 2220).
        val homeDecision = engine.evaluate(
            root,
            defaultConfig.copy(instagramEscapeTarget = InstagramEscapeTarget.HOME),
            screenWidth = screenW,
            screenHeight = screenH
        )
        val homeChosen = engine.findSafeEscapeTarget(
            nodes = root.flatten(),
            preferredTargets = homeDecision!!.preferredNavTargets,
            platform = homeDecision.platform,
            screenWidth = screenW,
            screenHeight = screenH
        )
        assertEquals("Home", homeChosen?.contentDescription)
        assertEquals(0, homeChosen?.boundsLeft)

        // Even if bottom-bar tabs are absent, avatar ("Profile picture of pookieland.fx") MUST NEVER be picked!
        val withoutTabs = root.children.filterNot { it.boundsTop == 2220 }
        val fallbackChosen = engine.findSafeEscapeTarget(
            nodes = withoutTabs,
            preferredTargets = decision.preferredNavTargets,
            platform = decision.platform,
            screenWidth = screenW,
            screenHeight = screenH
        )
        assertNull(fallbackChosen)
    }

    @Test
    fun `instagram normal home feed post with horizontal action bar stays allowed`() {
        val screenW = 1080
        val screenH = 2400
        val homeFeed = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = screenW, boundsBottom = screenH,
            children = listOf(
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Instagram", boundsLeft = 40, boundsTop = 90, boundsRight = 340, boundsBottom = 170),
                // Horizontal row of actions under a normal post (all same Y!)
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Like", boundsLeft = 40, boundsTop = 1480, boundsRight = 120, boundsBottom = 1560),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Comment", boundsLeft = 150, boundsTop = 1480, boundsRight = 230, boundsBottom = 1560),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Share", boundsLeft = 260, boundsTop = 1480, boundsRight = 340, boundsBottom = 1560),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Save", boundsLeft = 940, boundsTop = 1480, boundsRight = 1040, boundsBottom = 1560),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Home", isSelected = true, boundsLeft = 0, boundsTop = 2220, boundsRight = 216, boundsBottom = 2380)
            )
        )
        assertNull(engine.evaluate(homeFeed, defaultConfig, screenWidth = screenW, screenHeight = screenH))
    }

    @Test
    fun `instagram reels obfuscated vertical rail without header is still blocked`() {
        val screenW = 1080
        val screenH = 2400
        val railOnly = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = screenW, boundsBottom = screenH,
            children = listOf(
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Like", boundsLeft = 920, boundsTop = 1000, boundsRight = 1060, boundsBottom = 1100),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Comment", boundsLeft = 920, boundsTop = 1240, boundsRight = 1060, boundsBottom = 1340),
                UiNodeSnapshot(packageName = "com.instagram.android", contentDescription = "Send", boundsLeft = 920, boundsTop = 1480, boundsRight = 1060, boundsBottom = 1580),
                UiNodeSnapshot(packageName = "com.instagram.android", text = "Follow", boundsLeft = 400, boundsTop = 1940, boundsRight = 580, boundsBottom = 2020)
            )
        )
        val decision = engine.evaluate(railOnly, defaultConfig, screenWidth = screenW, screenHeight = screenH)
        assertNotNull(decision)
        assertEquals("ig_reels_rail_heuristic", decision?.ruleId)
    }

    @Test
    fun `zero frame bottom tab click interception blocks reels and shorts tabs only`() {
        val igReelsTab = UiNodeSnapshot(
            packageName = "com.instagram.android",
            contentDescription = "Reels",
            boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
        )
        assertNotNull(engine.shouldBlockBottomTabClick(igReelsTab, defaultConfig, screenHeight = 2400))

        val igCaptionMention = UiNodeSnapshot(
            packageName = "com.instagram.android",
            contentDescription = "Reels",
            boundsLeft = 60, boundsTop = 900, boundsRight = 300, boundsBottom = 980
        )
        assertNull(engine.shouldBlockBottomTabClick(igCaptionMention, defaultConfig, screenHeight = 2400))

        val ytShortsTab = UiNodeSnapshot(
            packageName = "com.google.android.youtube",
            contentDescription = "Shorts",
            boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
        )
        assertNotNull(engine.shouldBlockBottomTabClick(ytShortsTab, defaultConfig, screenHeight = 2400))
    }

    @Test
    fun `bfs flatten preserves bottom navigation bar even when deep feed subtree exceeds maxNodes`() {
        val deepLeaf = (1..20).fold(
            UiNodeSnapshot(packageName = "com.instagram.android", text = "deep")
        ) { acc, i ->
            UiNodeSnapshot(packageName = "com.instagram.android", text = "layer_$i", children = listOf(acc))
        }
        val bottomTab = UiNodeSnapshot(
            packageName = "com.instagram.android",
            contentDescription = "Reels",
            isSelected = true,
            boundsLeft = 216, boundsTop = 2220, boundsRight = 432, boundsBottom = 2380
        )
        val root = UiNodeSnapshot(
            packageName = "com.instagram.android",
            boundsLeft = 0, boundsTop = 0, boundsRight = 1080, boundsBottom = 2400,
            children = listOf(deepLeaf, bottomTab)
        )
        val shallowFlat = root.flatten(maxDepth = 25, maxNodes = 5)
        assertTrue(shallowFlat.any { it.contentDescription == "Reels" && it.isSelected })
    }

    @Test
    fun `youtube safe escape never clicks creator channel button or video title`() {
        val screenW = 1080
        val screenH = 2400
        val ytNodes = listOf(
            UiNodeSnapshot(
                packageName = "com.google.android.youtube",
                text = "Home renovation tour",
                isClickable = true,
                boundsLeft = 40, boundsTop = 1800, boundsRight = 800, boundsBottom = 1880
            ),
            UiNodeSnapshot(
                packageName = "com.google.android.youtube",
                contentDescription = "Subscribe to @HomeChannel",
                isClickable = true,
                boundsLeft = 40, boundsTop = 1900, boundsRight = 400, boundsBottom = 1980
            ),
            UiNodeSnapshot(
                packageName = "com.google.android.youtube",
                viewIdResourceName = "com.google.android.youtube:id/tab_home",
                contentDescription = "Home",
                isSelected = false,
                isClickable = true,
                boundsLeft = 0, boundsTop = 2220, boundsRight = 216, boundsBottom = 2380
            )
        )
        val target = engine.findSafeEscapeTarget(
            nodes = ytNodes,
            preferredTargets = RuleMatcherEngine.YOUTUBE_ESCAPE_TABS,
            platform = "YouTube",
            screenWidth = screenW,
            screenHeight = screenH
        )
        assertNotNull(target)
        assertEquals("com.google.android.youtube:id/tab_home", target?.viewIdResourceName)
    }
}
