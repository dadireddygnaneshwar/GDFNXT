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
        assertEquals("ig_reels", decision?.ruleId)
        assertEquals(listOf("Home", "Direct", "Profile"), decision?.preferredNavTargets)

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
}
