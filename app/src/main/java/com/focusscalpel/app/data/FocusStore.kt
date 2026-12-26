package com.focusscalpel.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import android.provider.Settings
import com.focusscalpel.app.core.BoredomChallengeType
import com.focusscalpel.app.core.CustomBlockRule
import com.focusscalpel.app.core.LockClockState
import com.focusscalpel.app.core.MonotonicLockClock
import com.focusscalpel.app.core.RuleConfig
import com.focusscalpel.app.core.TamperGuardConfig
import com.focusscalpel.app.core.UnlockPolicyConfig
import com.focusscalpel.app.core.UnlockPolicyEngine
import com.focusscalpel.app.core.WeeklyWindow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

enum class AuditEventType(val code: String) {
    BLOCKED_FEED("BLOCKED_FEED"),
    TAMPER_BLOCKED("TAMPER_BLOCKED"),
    CLOCK_TAMPER("CLOCK_TAMPER"),
    UNLOCK_EVENT("UNLOCK_EVENT"),
    SYSTEM("SYSTEM")
}

data class AuditLogEntry(
    val id: Long,
    val timestampWallMs: Long,
    val dayKey: String,
    val type: AuditEventType,
    val target: String,
    val detail: String
)

data class InspectedNodeSnapshot(
    val packageName: String,
    val viewId: String,
    val className: String,
    val text: String,
    val contentDescription: String,
    val isSelected: Boolean,
    val capturedWallMs: Long
)

private class AuditDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts_wall INTEGER NOT NULL,
                day_key TEXT NOT NULL,
                event_type TEXT NOT NULL,
                target TEXT NOT NULL,
                detail TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_logs_day ON logs(day_key)")
        db.execSQL("CREATE INDEX idx_logs_type ON logs(event_type)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations preserved cleanly.
    }

    companion object {
        private const val DB_NAME = "focusscalpel_audit.db"
        private const val DB_VERSION = 1
    }
}

/**
 * 100% local, zero-network persistence layer for FocusScalpel.
 * Uses SharedPreferences for low-latency configuration/clock state and
 * SQLiteOpenHelper for daily/weekly Shield Counters and chronological Audit Logs.
 */
class FocusStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dbHelper = AuditDatabaseHelper(appContext)
    val lockClock = MonotonicLockClock()

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    @Volatile
    var lastInspectedNode: InspectedNodeSnapshot? = null
        private set

    fun notifyChanged() {
        _revision.value = _revision.value + 1
    }

    fun updateLastInspectedNode(node: InspectedNodeSnapshot) {
        lastInspectedNode = node
        notifyChanged()
    }

    fun currentBootCount(): Int {
        return try {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
        } catch (_: Exception) {
            -1
        }
    }

    // ---- Rule Config ----

    fun loadRuleConfig(): RuleConfig {
        val extraYt = prefs.getStringSet(KEY_EXTRA_YT_PKGS, emptySet())?.toSet() ?: emptySet()
        val intentPkgs = prefs.getStringSet(
            KEY_INTENT_PKGS,
            setOf("com.google.android.youtube", "com.instagram.android")
        )?.toSet() ?: setOf("com.google.android.youtube", "com.instagram.android")

        return RuleConfig(
            blockYouTubeShorts = prefs.getBoolean(KEY_BLOCK_YT_SHORTS, true),
            blockYouTubeShortsShelf = prefs.getBoolean(KEY_BLOCK_YT_SHELF, false),
            extraYouTubePackages = extraYt,
            blockInstagramReels = prefs.getBoolean(KEY_BLOCK_IG_REELS, true),
            blockInstagramExplore = prefs.getBoolean(KEY_BLOCK_IG_EXPLORE, true),
            blockInstagramStories = prefs.getBoolean(KEY_BLOCK_IG_STORIES, false),
            blockBrowserShortsUrls = prefs.getBoolean(KEY_BLOCK_BROWSER_SHORTS, true),
            blockFacebookReels = prefs.getBoolean(KEY_BLOCK_FB_REELS, true),
            blockSnapchatSpotlight = prefs.getBoolean(KEY_BLOCK_SNAP_SPOTLIGHT, true),
            intentCheckEnabled = prefs.getBoolean(KEY_INTENT_CHECK_ENABLED, false),
            intentCheckPackages = intentPkgs,
            customRules = loadCustomRules()
        )
    }

    fun saveRuleConfig(config: RuleConfig) {
        prefs.edit()
            .putBoolean(KEY_BLOCK_YT_SHORTS, config.blockYouTubeShorts)
            .putBoolean(KEY_BLOCK_YT_SHELF, config.blockYouTubeShortsShelf)
            .putStringSet(KEY_EXTRA_YT_PKGS, config.extraYouTubePackages)
            .putBoolean(KEY_BLOCK_IG_REELS, config.blockInstagramReels)
            .putBoolean(KEY_BLOCK_IG_EXPLORE, config.blockInstagramExplore)
            .putBoolean(KEY_BLOCK_IG_STORIES, config.blockInstagramStories)
            .putBoolean(KEY_BLOCK_BROWSER_SHORTS, config.blockBrowserShortsUrls)
            .putBoolean(KEY_BLOCK_FB_REELS, config.blockFacebookReels)
            .putBoolean(KEY_BLOCK_SNAP_SPOTLIGHT, config.blockSnapchatSpotlight)
            .putBoolean(KEY_INTENT_CHECK_ENABLED, config.intentCheckEnabled)
            .putStringSet(KEY_INTENT_PKGS, config.intentCheckPackages)
            .putString(KEY_CUSTOM_RULES_JSON, serializeCustomRules(config.customRules))
            .apply()
        notifyChanged()
    }

    private fun loadCustomRules(): List<CustomBlockRule> {
        val raw = prefs.getString(KEY_CUSTOM_RULES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<CustomBlockRule>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    CustomBlockRule(
                        id = obj.optString("id", "rule_$i"),
                        label = obj.optString("label", "Custom Rule"),
                        packageName = obj.optString("pkg", ""),
                        viewIdContains = obj.optString("viewId", ""),
                        textOrDescContains = obj.optString("text", ""),
                        requireSelected = obj.optBoolean("selected", false),
                        escapeNavTarget = obj.optString("escape", "Home"),
                        enabled = obj.optBoolean("enabled", true)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeCustomRules(rules: List<CustomBlockRule>): String {
        val arr = JSONArray()
        for (rule in rules) {
            val obj = JSONObject()
                .put("id", rule.id)
                .put("label", rule.label)
                .put("pkg", rule.packageName)
                .put("viewId", rule.viewIdContains)
                .put("text", rule.textOrDescContains)
                .put("selected", rule.requireSelected)
                .put("escape", rule.escapeNavTarget)
                .put("enabled", rule.enabled)
            arr.put(obj)
        }
        return arr.toString()
    }

    // ---- Tamper Guard & Service Options ----

    fun loadTamperGuardConfig(): TamperGuardConfig {
        return TamperGuardConfig(
            guardAppInfo = prefs.getBoolean(KEY_GUARD_APP_INFO, true),
            guardUninstallDialog = prefs.getBoolean(KEY_GUARD_UNINSTALL, true),
            guardAccessibility = prefs.getBoolean(KEY_GUARD_A11Y, true),
            guardDeviceAdmin = prefs.getBoolean(KEY_GUARD_ADMIN, true),
            guardDateTime = prefs.getBoolean(KEY_GUARD_DATETIME, true),
            guardDeveloperOptions = prefs.getBoolean(KEY_GUARD_DEV_OPTS, false),
            guardAppCloner = prefs.getBoolean(KEY_GUARD_CLONER, false),
            inspectAllWindows = prefs.getBoolean(KEY_GUARD_MULTI_WINDOW, true)
        )
    }

    fun saveTamperGuardConfig(config: TamperGuardConfig) {
        prefs.edit()
            .putBoolean(KEY_GUARD_APP_INFO, config.guardAppInfo)
            .putBoolean(KEY_GUARD_UNINSTALL, config.guardUninstallDialog)
            .putBoolean(KEY_GUARD_A11Y, config.guardAccessibility)
            .putBoolean(KEY_GUARD_ADMIN, config.guardDeviceAdmin)
            .putBoolean(KEY_GUARD_DATETIME, config.guardDateTime)
            .putBoolean(KEY_GUARD_DEV_OPTS, config.guardDeveloperOptions)
            .putBoolean(KEY_GUARD_CLONER, config.guardAppCloner)
            .putBoolean(KEY_GUARD_MULTI_WINDOW, config.inspectAllWindows)
            .apply()
        notifyChanged()
    }

    fun isStrictModeArmed(): Boolean = prefs.getBoolean(KEY_STRICT_ARMED, false)

    fun setStrictModeArmed(armed: Boolean) {
        prefs.edit().putBoolean(KEY_STRICT_ARMED, armed).apply()
        logEvent(
            AuditEventType.UNLOCK_EVENT,
            if (armed) "Strict Mode Armed" else "Strict Mode Disarmed",
            if (armed) "Anti-deletion & Settings Guard activated" else "Protection returned to normal mode"
        )
        notifyChanged()
    }

    fun isLiveNodeInspectorEnabled(): Boolean = prefs.getBoolean(KEY_LIVE_INSPECTOR, false)

    fun setLiveNodeInspectorEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIVE_INSPECTOR, enabled).apply()
        notifyChanged()
    }

    fun isPersistentNotificationEnabled(): Boolean = prefs.getBoolean(KEY_PERSISTENT_NOTIF, false)

    fun setPersistentNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PERSISTENT_NOTIF, enabled).apply()
        notifyChanged()
    }

    // ---- Unlock Policy ----

    fun loadUnlockPolicy(): UnlockPolicyConfig {
        val typeRaw = prefs.getString(KEY_BOREDOM_TYPE, BoredomChallengeType.HASH_TRANSCRIPTION.name)
        val challengeType = runCatching { BoredomChallengeType.valueOf(typeRaw ?: "") }
            .getOrDefault(BoredomChallengeType.HASH_TRANSCRIPTION)
        val weekly = WeeklyWindow(
            enabled = prefs.getBoolean(KEY_WEEKLY_ENABLED, false),
            dayOfWeek = prefs.getInt(KEY_WEEKLY_DAY, DayOfWeek.SUNDAY.value),
            startMinuteOfDay = prefs.getInt(KEY_WEEKLY_START_MIN, 10 * 60),
            endMinuteOfDay = prefs.getInt(KEY_WEEKLY_END_MIN, 10 * 60 + 30)
        )
        return UnlockPolicyConfig(
            cooldownEnabled = prefs.getBoolean(KEY_COOLDOWN_ENABLED, true),
            cooldownDurationMinutes = prefs.getInt(KEY_COOLDOWN_MINUTES, 60),
            weeklyWindow = weekly,
            boredomGateEnabled = prefs.getBoolean(KEY_BOREDOM_ENABLED, false),
            boredomChallengeType = challengeType,
            recoveryKeyHashHex = prefs.getString(KEY_RECOVERY_HASH, "") ?: "",
            recoveryKeySaltHex = prefs.getString(KEY_RECOVERY_SALT, "") ?: "",
            recoveryKeyConfirmed = prefs.getBoolean(KEY_RECOVERY_CONFIRMED, false)
        )
    }

    fun saveUnlockPolicy(policy: UnlockPolicyConfig) {
        prefs.edit()
            .putBoolean(KEY_COOLDOWN_ENABLED, policy.cooldownEnabled)
            .putInt(KEY_COOLDOWN_MINUTES, policy.cooldownDurationMinutes)
            .putBoolean(KEY_WEEKLY_ENABLED, policy.weeklyWindow.enabled)
            .putInt(KEY_WEEKLY_DAY, policy.weeklyWindow.dayOfWeek)
            .putInt(KEY_WEEKLY_START_MIN, policy.weeklyWindow.startMinuteOfDay)
            .putInt(KEY_WEEKLY_END_MIN, policy.weeklyWindow.endMinuteOfDay)
            .putBoolean(KEY_BOREDOM_ENABLED, policy.boredomGateEnabled)
            .putString(KEY_BOREDOM_TYPE, policy.boredomChallengeType.name)
            .putString(KEY_RECOVERY_HASH, policy.recoveryKeyHashHex)
            .putString(KEY_RECOVERY_SALT, policy.recoveryKeySaltHex)
            .putBoolean(KEY_RECOVERY_CONFIRMED, policy.recoveryKeyConfirmed)
            .apply()
        notifyChanged()
    }

    // ---- Monotonic Clock & Safe Maintenance Mode ----

    fun loadClockState(): LockClockState {
        return LockClockState(
            isCooldownActive = prefs.getBoolean(KEY_CLK_ACTIVE, false),
            lockEndWallTimeMs = prefs.getLong(KEY_CLK_END_WALL, 0L),
            remainingDurationMs = prefs.getLong(KEY_CLK_REMAINING, 0L),
            lastWallTimeMs = prefs.getLong(KEY_CLK_LAST_WALL, 0L),
            lastElapsedRealtimeMs = prefs.getLong(KEY_CLK_LAST_ELAPSED, 0L),
            bootCount = prefs.getInt(KEY_CLK_BOOT_COUNT, -1),
            tamperEventsCount = prefs.getInt(KEY_CLK_TAMPER_COUNT, 0)
        )
    }

    fun saveClockState(state: LockClockState) {
        prefs.edit()
            .putBoolean(KEY_CLK_ACTIVE, state.isCooldownActive)
            .putLong(KEY_CLK_END_WALL, state.lockEndWallTimeMs)
            .putLong(KEY_CLK_REMAINING, state.remainingDurationMs)
            .putLong(KEY_CLK_LAST_WALL, state.lastWallTimeMs)
            .putLong(KEY_CLK_LAST_ELAPSED, state.lastElapsedRealtimeMs)
            .putInt(KEY_CLK_BOOT_COUNT, state.bootCount)
            .putInt(KEY_CLK_TAMPER_COUNT, state.tamperEventsCount)
            .commit()
    }

    fun startUnlockCooldown(): LockClockState {
        val policy = loadUnlockPolicy()
        val durationMs = policy.cooldownDurationMinutes.coerceAtLeast(15) * 60_000L
        val existing = loadClockState()
        val next = lockClock.startCooldown(
            durationMs = durationMs,
            nowWallMs = System.currentTimeMillis(),
            nowElapsedMs = SystemClock.elapsedRealtime(),
            currentBootCount = currentBootCount(),
            existingTamperCount = existing.tamperEventsCount
        )
        saveClockState(next)
        logEvent(
            AuditEventType.UNLOCK_EVENT,
            "Cooldown Requested",
            "Cooling-off timer started (${policy.cooldownDurationMinutes} min)"
        )
        notifyChanged()
        return next
    }

    fun cancelUnlockCooldown() {
        val cleared = lockClock.cancelCooldown(loadClockState())
        saveClockState(cleared)
        logEvent(AuditEventType.UNLOCK_EVENT, "Cooldown Cancelled", "Kept Strict Mode active")
        notifyChanged()
    }

    /**
     * Advances the monotonic lock clock and automatically opens Safe Maintenance Mode
     * when the countdown hits 00:00:00. Returns true if Maintenance Mode just opened.
     */
    fun tickMonotonicClock(): Boolean {
        val state = loadClockState()
        if (!state.isCooldownActive) return false
        val result = lockClock.tick(
            state = state,
            nowWallMs = System.currentTimeMillis(),
            nowElapsedMs = SystemClock.elapsedRealtime(),
            currentBootCount = currentBootCount()
        )
        saveClockState(result.state)
        if (result.tamperDetected) {
            val deltaSec = result.tamperDeltaMs / 1000L
            logEvent(
                AuditEventType.CLOCK_TAMPER,
                "Clock Tamper Blocked",
                "Rejected wall-clock shift of ${deltaSec}s; monotonic timer preserved."
            )
        }
        if (result.rebootDetected) {
            logEvent(
                AuditEventType.SYSTEM,
                "Reboot Guard Preserved",
                "Cooldown resumed with ${lockClock.formatRemaining(result.state.remainingDurationMs)} remaining."
            )
        }
        if (result.unlocked) {
            openMaintenanceMode("Cooldown timer completed")
            return true
        }
        if (result.tamperDetected || result.rebootDetected) {
            notifyChanged()
        }
        return false
    }

    fun openMaintenanceMode(reason: String, durationMs: Long = UnlockPolicyEngine.DEFAULT_MAINTENANCE_DURATION_MS) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        prefs.edit()
            .putLong(KEY_MAINT_UNTIL_ELAPSED, nowElapsed + durationMs)
            .putLong(KEY_MAINT_UNTIL_WALL, nowWall + durationMs)
            .putInt(KEY_MAINT_BOOT_COUNT, currentBootCount())
            .commit()
        saveClockState(lockClock.cancelCooldown(loadClockState()))
        logEvent(
            AuditEventType.UNLOCK_EVENT,
            "Safe Maintenance Mode",
            "$reason — Settings Guard paused for ${durationMs / 60_000L} min."
        )
        notifyChanged()
    }

    fun closeMaintenanceMode() {
        prefs.edit()
            .putLong(KEY_MAINT_UNTIL_ELAPSED, 0L)
            .putLong(KEY_MAINT_UNTIL_WALL, 0L)
            .putInt(KEY_MAINT_BOOT_COUNT, -1)
            .commit()
        notifyChanged()
    }

    fun getMaintenanceRemainingMs(): Long {
        val savedBoot = prefs.getInt(KEY_MAINT_BOOT_COUNT, -1)
        val curBoot = currentBootCount()
        if (savedBoot >= 0 && curBoot >= 0 && savedBoot != curBoot) {
            return 0L
        }
        val untilElapsed = prefs.getLong(KEY_MAINT_UNTIL_ELAPSED, 0L)
        if (untilElapsed <= 0L) return 0L
        val remaining = untilElapsed - SystemClock.elapsedRealtime()
        return if (remaining > 0L) remaining else 0L
    }

    fun isMaintenanceModeActive(): Boolean {
        val untilElapsed = prefs.getLong(KEY_MAINT_UNTIL_ELAPSED, 0L)
        val savedBoot = prefs.getInt(KEY_MAINT_BOOT_COUNT, -1)
        val curBoot = currentBootCount()
        val validTimerUntil = if (savedBoot >= 0 && curBoot >= 0 && savedBoot != curBoot) 0L else untilElapsed
        return UnlockPolicyEngine.isMaintenanceActive(
            maintenanceUntilElapsedMs = validTimerUntil,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            weeklyWindow = loadUnlockPolicy().weeklyWindow,
            nowZoned = ZonedDateTime.now()
        )
    }

    fun isTamperGuardCurrentlyEnforced(): Boolean {
        return isStrictModeArmed() && !isMaintenanceModeActive()
    }

    fun describeAvailableSafeUnlock(): String {
        val policy = loadUnlockPolicy()
        val clock = loadClockState()
        if (clock.isCooldownActive) {
            return "Cooldown active: ${lockClock.formatRemaining(clock.remainingDurationMs)} left"
        }
        val parts = mutableListOf<String>()
        if (policy.cooldownEnabled) parts.add("${policy.cooldownDurationMinutes}m cooldown")
        if (policy.weeklyWindow.enabled) parts.add(policy.weeklyWindow.formatSummary())
        if (policy.boredomGateEnabled) parts.add("Boredom Gate")
        if (policy.recoveryKeyHashHex.isNotEmpty()) parts.add("Recovery Key")
        return if (parts.isEmpty()) "Open FocusScalpel to unlock" else "Safe unlock: ${parts.joinToString(" · ")}"
    }

    fun clearAllForUninstall() {
        prefs.edit()
            .putBoolean(KEY_STRICT_ARMED, false)
            .putBoolean(KEY_CLK_ACTIVE, false)
            .putLong(KEY_CLK_REMAINING, 0L)
            .putLong(KEY_MAINT_UNTIL_ELAPSED, 0L)
            .commit()
        notifyChanged()
    }

    // ---- Audit Logs & Counters (SQLite) ----

    fun logEvent(type: AuditEventType, target: String, detail: String) {
        val now = System.currentTimeMillis()
        val dayKey = LocalDate.now().toString()
        try {
            val values = ContentValues().apply {
                put("ts_wall", now)
                put("day_key", dayKey)
                put("event_type", type.code)
                put("target", target)
                put("detail", detail)
            }
            val db = dbHelper.writableDatabase
            db.insert("logs", null, values)
            // Keep audit DB ultra-light: retain most recent 400 rows.
            db.execSQL(
                "DELETE FROM logs WHERE id NOT IN (SELECT id FROM logs ORDER BY id DESC LIMIT 400)"
            )
        } catch (_: Exception) {
            // Never crash AccessibilityService on storage hiccup.
        }
        notifyChanged()
    }

    fun getTodayBlockedCount(): Int {
        val today = LocalDate.now().toString()
        return queryCount(
            "SELECT COUNT(*) FROM logs WHERE day_key = ? AND event_type = ?",
            arrayOf(today, AuditEventType.BLOCKED_FEED.code)
        )
    }

    fun getWeekBlockedCount(): Int {
        val since = LocalDate.now().minusDays(6).toString()
        return queryCount(
            "SELECT COUNT(*) FROM logs WHERE day_key >= ? AND event_type = ?",
            arrayOf(since, AuditEventType.BLOCKED_FEED.code)
        )
    }

    fun getTamperBlockedCount(): Int {
        return queryCount(
            "SELECT COUNT(*) FROM logs WHERE event_type IN (?, ?)",
            arrayOf(AuditEventType.TAMPER_BLOCKED.code, AuditEventType.CLOCK_TAMPER.code)
        )
    }

    fun getRecentLogs(limit: Int = 80): List<AuditLogEntry> {
        val list = ArrayList<AuditLogEntry>(limit.coerceAtMost(100))
        try {
            val db = dbHelper.readableDatabase
            db.rawQuery(
                "SELECT id, ts_wall, day_key, event_type, target, detail FROM logs ORDER BY id DESC LIMIT ?",
                arrayOf(limit.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val code = c.getString(3)
                    val type = AuditEventType.entries.firstOrNull { it.code == code } ?: AuditEventType.SYSTEM
                    list.add(
                        AuditLogEntry(
                            id = c.getLong(0),
                            timestampWallMs = c.getLong(1),
                            dayKey = c.getString(2),
                            type = type,
                            target = c.getString(4),
                            detail = c.getString(5)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return list
    }

    fun clearLogs() {
        try {
            dbHelper.writableDatabase.delete("logs", null, null)
        } catch (_: Exception) {
        }
        notifyChanged()
    }

    private fun queryCount(sql: String, args: Array<String>): Int {
        return try {
            dbHelper.readableDatabase.rawQuery(sql, args).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        } catch (_: Exception) {
            0
        }
    }

    companion object {
        private const val PREFS_NAME = "focusscalpel_prefs"

        private const val KEY_BLOCK_YT_SHORTS = "block_yt_shorts"
        private const val KEY_BLOCK_YT_SHELF = "block_yt_shelf"
        private const val KEY_EXTRA_YT_PKGS = "extra_yt_pkgs"
        private const val KEY_BLOCK_IG_REELS = "block_ig_reels"
        private const val KEY_BLOCK_IG_EXPLORE = "block_ig_explore"
        private const val KEY_BLOCK_IG_STORIES = "block_ig_stories"
        private const val KEY_BLOCK_BROWSER_SHORTS = "block_browser_shorts"
        private const val KEY_BLOCK_FB_REELS = "block_fb_reels"
        private const val KEY_BLOCK_SNAP_SPOTLIGHT = "block_snap_spotlight"
        private const val KEY_INTENT_CHECK_ENABLED = "intent_check_enabled"
        private const val KEY_INTENT_PKGS = "intent_check_pkgs"
        private const val KEY_CUSTOM_RULES_JSON = "custom_rules_json"

        private const val KEY_GUARD_APP_INFO = "guard_app_info"
        private const val KEY_GUARD_UNINSTALL = "guard_uninstall"
        private const val KEY_GUARD_A11Y = "guard_a11y"
        private const val KEY_GUARD_ADMIN = "guard_admin"
        private const val KEY_GUARD_DATETIME = "guard_datetime"
        private const val KEY_GUARD_DEV_OPTS = "guard_dev_opts"
        private const val KEY_GUARD_CLONER = "guard_cloner"
        private const val KEY_GUARD_MULTI_WINDOW = "guard_multi_window"

        private const val KEY_STRICT_ARMED = "strict_armed"
        private const val KEY_LIVE_INSPECTOR = "live_inspector"
        private const val KEY_PERSISTENT_NOTIF = "persistent_notif"

        private const val KEY_COOLDOWN_ENABLED = "cooldown_enabled"
        private const val KEY_COOLDOWN_MINUTES = "cooldown_minutes"
        private const val KEY_WEEKLY_ENABLED = "weekly_enabled"
        private const val KEY_WEEKLY_DAY = "weekly_day"
        private const val KEY_WEEKLY_START_MIN = "weekly_start_min"
        private const val KEY_WEEKLY_END_MIN = "weekly_end_min"
        private const val KEY_BOREDOM_ENABLED = "boredom_enabled"
        private const val KEY_BOREDOM_TYPE = "boredom_type"
        private const val KEY_RECOVERY_HASH = "recovery_hash"
        private const val KEY_RECOVERY_SALT = "recovery_salt"
        private const val KEY_RECOVERY_CONFIRMED = "recovery_confirmed"

        private const val KEY_CLK_ACTIVE = "clk_active"
        private const val KEY_CLK_END_WALL = "clk_end_wall"
        private const val KEY_CLK_REMAINING = "clk_remaining"
        private const val KEY_CLK_LAST_WALL = "clk_last_wall"
        private const val KEY_CLK_LAST_ELAPSED = "clk_last_elapsed"
        private const val KEY_CLK_BOOT_COUNT = "clk_boot_count"
        private const val KEY_CLK_TAMPER_COUNT = "clk_tamper_count"

        private const val KEY_MAINT_UNTIL_ELAPSED = "maint_until_elapsed"
        private const val KEY_MAINT_UNTIL_WALL = "maint_until_wall"
        private const val KEY_MAINT_BOOT_COUNT = "maint_boot_count"

        @Volatile
        private var instance: FocusStore? = null

        fun get(context: Context): FocusStore {
            return instance ?: synchronized(this) {
                instance ?: FocusStore(context).also { instance = it }
            }
        }
    }
}
