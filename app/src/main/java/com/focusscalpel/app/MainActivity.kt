package com.focusscalpel.app

import android.app.Activity
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.focusscalpel.app.core.FocusProfile
import com.focusscalpel.app.core.RulePackCodec
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.data.InspectedNodeSnapshot
import com.focusscalpel.app.ui.AddCustomRuleDialog
import com.focusscalpel.app.ui.ArmorScreen
import com.focusscalpel.app.ui.AuditLogScreen
import com.focusscalpel.app.ui.BoredomGateDialog
import com.focusscalpel.app.ui.DeviceAdminHelpDialog
import com.focusscalpel.app.ui.FocusColors
import com.focusscalpel.app.ui.FocusScalpelTheme
import com.focusscalpel.app.ui.RecoveryKeyUnlockDialog
import com.focusscalpel.app.ui.ScalpelIcons
import com.focusscalpel.app.ui.ScalpelRulesScreen
import com.focusscalpel.app.ui.ShieldScreen
import com.focusscalpel.app.ui.StatusPill
import com.focusscalpel.app.ui.StrictModeArmWizardDialog
import com.focusscalpel.app.ui.TabularMonoStyle
import com.focusscalpel.app.ui.TotpSetupDialog
import com.focusscalpel.app.ui.TotpUnlockDialog
import com.focusscalpel.app.util.NotificationHelper
import com.focusscalpel.app.util.ProtectionHelpers
import com.focusscalpel.app.widget.FocusStatusWidgetProvider
import com.focusscalpel.app.worker.ClockHeartbeatWorker
import kotlinx.coroutines.delay

private enum class FocusTab(val label: String, val icon: ImageVector) {
    SHIELD("Shield", ScalpelIcons.Shield),
    SCALPEL("Scalpel", ScalpelIcons.Scalpel),
    ARMOR("Armor", ScalpelIcons.Armor),
    LOG("Log", ScalpelIcons.Log)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)
        ClockHeartbeatWorker.schedule(this)
        val store = FocusStore.get(this)
        setContent {
            FocusScalpelTheme {
                FocusScalpelApp(store)
            }
        }
    }
}

@Composable
private fun FocusScalpelApp(store: FocusStore) {
    val context = LocalContext.current
    val revision by store.revision.collectAsState()
    var resumeTick by remember { mutableIntStateOf(0) }
    var secondTick by remember { mutableIntStateOf(0) }
    var currentTab by remember { mutableStateOf(FocusTab.SHIELD) }

    // Dialog states
    var showArmWizard by remember { mutableStateOf(false) }
    var showRecoveryUnlock by remember { mutableStateOf(false) }
    var showBoredomGate by remember { mutableStateOf(false) }
    var showTotpSetup by remember { mutableStateOf(false) }
    var showTotpUnlock by remember { mutableStateOf(false) }
    var adminHelpNote by remember { mutableStateOf<String?>(null) }
    var adminLaunchElapsedMs by remember { mutableLongStateOf(0L) }
    var customRulePrefill by remember { mutableStateOf<Pair<Boolean, InspectedNodeSnapshot?>>(false to null) }

    // Activity-scoped Device Admin launcher (NO FLAG_ACTIVITY_NEW_TASK!)
    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        resumeTick++
        val elapsed = SystemClock.elapsedRealtime() - adminLaunchElapsedMs
        val activeNow = ProtectionHelpers.isDeviceAdminActive(context)
        when {
            activeNow -> {
                Toast.makeText(context, "Device Admin enabled!", Toast.LENGTH_SHORT).show()
            }
            result.resultCode != Activity.RESULT_OK && elapsed < 500L -> {
                adminHelpNote = "System closed the Device Admin prompt immediately (${elapsed}ms). Use the manual fallback below."
            }
            else -> {
                Toast.makeText(context, "Device Admin was not activated.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Offline JSON Rule Pack Export (Storage Access Framework — zero internet/storage permissions!)
    val exportRulePackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val cfg = store.loadRuleConfig()
                val json = RulePackCodec.exportRulePackJson(cfg.customRules, cfg.extraYouTubePackages)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Exported rule pack (${cfg.customRules.size} rules).", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Offline JSON Rule Pack Import
    val importRulePackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: return@rememberLauncherForActivityResult
                val imported = RulePackCodec.importRulePackJson(text)
                if (imported == null) {
                    Toast.makeText(context, "Invalid rule pack JSON.", Toast.LENGTH_SHORT).show()
                    return@rememberLauncherForActivityResult
                }
                val current = store.loadRuleConfig()
                val existingIds = current.customRules.map { it.id }.toSet()
                val mergedRules = current.customRules + imported.rules.filterNot { it.id in existingIds }
                val mergedYt = current.extraYouTubePackages + imported.extraYouTubePackages
                store.saveRuleConfig(current.copy(customRules = mergedRules, extraYouTubePackages = mergedYt))
                Toast.makeText(context, "Imported ${imported.rules.size} rule(s) (v${imported.schemaVersion}).", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Import failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Re-check permissions immediately on resume.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        store.tickMonotonicClock()
        if (store.checkAndCompletePomodoro()) {
            Toast.makeText(context, "Pomodoro complete! Mindful break credit earned.", Toast.LENGTH_SHORT).show()
        }
        FocusStatusWidgetProvider.updateAll(context)
        resumeTick++
    }

    // 1-second UI ticker ONLY while a cooldown, maintenance, or Pomodoro timer is active.
    val isAnyTimerActive = remember(revision, resumeTick, secondTick) {
        store.loadClockState().isCooldownActive ||
            store.getMaintenanceRemainingMs() > 0L ||
            store.getPomodoroEndWallMs() > 0L
    }
    LaunchedEffect(isAnyTimerActive) {
        while (isAnyTimerActive) {
            delay(1_000L)
            if (store.tickMonotonicClock()) {
                NotificationHelper.postMaintenanceUnlockedNotification(context)
            }
            if (store.checkAndCompletePomodoro()) {
                Toast.makeText(context, "Pomodoro complete! Mindful break credit earned.", Toast.LENGTH_SHORT).show()
            }
            secondTick++
        }
    }

    val stateKey = Triple(revision, resumeTick, secondTick)
    val health = remember(resumeTick, revision) { ProtectionHelpers.checkHealth(context) }
    val ruleConfig = remember(revision) { store.loadRuleConfig() }
    val tamperConfig = remember(revision) { store.loadTamperGuardConfig() }
    val policy = remember(revision) { store.loadUnlockPolicy() }
    val schedule = remember(revision) { store.loadFocusSchedule() }
    val strictArmed = remember(revision) { store.isStrictModeArmed() }
    val guardMasterEnabled = remember(revision) { store.isGuardMasterEnabled() }
    val maintenanceActive = remember(stateKey) { store.isMaintenanceModeActive() }
    val maintenanceRemainingMs = remember(stateKey) { store.getMaintenanceRemainingMs() }
    val clockState = remember(stateKey) { store.loadClockState() }
    val pomodoroEndWallMs = remember(stateKey) { store.getPomodoroEndWallMs() }
    val earnedBreakMinutes = remember(stateKey) { store.getEarnedBreakMinutesToday() }
    val inspectorEnabled = remember(revision) { store.isLiveNodeInspectorEnabled() }
    val persistentNotif = remember(revision) { store.isPersistentNotificationEnabled() }
    val lastNode = remember(revision) { store.lastInspectedNode }
    val analytics = remember(revision, currentTab) { store.getAnalyticsSummary() }
    val logs = remember(revision, currentTab) {
        if (currentTab == FocusTab.LOG) store.getRecentLogs(80) else emptyList()
    }

    val rulesLocked = strictArmed && !maintenanceActive
    val canSafeUninstall = !strictArmed || maintenanceActive

    Scaffold(
        containerColor = FocusColors.OledBlack,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = FocusColors.OledBlack,
                    titleContentColor = FocusColors.TextPrimary
                ),
                title = {
                    Column {
                        Text("FocusScalpel", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = FocusColors.TextPrimary)
                        Text(
                            "SURGICAL ANTI-DOOMSCROLL • GD",
                            style = TabularMonoStyle.copy(fontSize = 9.sp, letterSpacing = 1.4.sp, color = FocusColors.ShieldEmerald)
                        )
                    }
                },
                actions = {
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        when {
                            maintenanceActive -> StatusPill("MAINTENANCE", FocusColors.SurgicalCyan)
                            !guardMasterEnabled -> StatusPill("PAUSED", FocusColors.StrictAmber)
                            strictArmed -> StatusPill("IRONCLAD", FocusColors.TamperRed)
                            health.accessibilityEnabled -> StatusPill("ACTIVE", FocusColors.ShieldEmerald)
                            else -> StatusPill("SETUP", FocusColors.StrictAmber)
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = FocusColors.ElevatedSlate, tonalElevation = 0.dp) {
                FocusTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = { Icon(imageVector = tab.icon, contentDescription = tab.label, modifier = Modifier.size(21.dp)) },
                        label = { Text(tab.label, fontSize = 11.sp, fontWeight = FontWeight.Medium) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = FocusColors.ShieldEmerald,
                            selectedTextColor = FocusColors.ShieldEmerald,
                            unselectedIconColor = FocusColors.TextSecondary,
                            unselectedTextColor = FocusColors.TextSecondary,
                            indicatorColor = FocusColors.ShieldEmerald.copy(alpha = 0.14f)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (currentTab) {
                FocusTab.SHIELD -> ShieldScreen(
                    health = health,
                    guardMasterEnabled = guardMasterEnabled,
                    strictArmed = strictArmed,
                    maintenanceActive = maintenanceActive,
                    maintenanceRemainingMs = maintenanceRemainingMs,
                    clockState = clockState,
                    policy = policy,
                    schedule = schedule,
                    pomodoroEndWallMs = pomodoroEndWallMs,
                    earnedBreakMinutes = earnedBreakMinutes,
                    todayBlocked = analytics.todayBlocked,
                    weekBlocked = analytics.weekBlocked,
                    tamperBlocked = analytics.tamperBlocked,
                    minutesSavedTotal = analytics.minutesSavedTotal,
                    streakDays = analytics.urgeSurvivalStreakDays,
                    onToggleMasterGuard = { enabled ->
                        store.setGuardMasterEnabled(enabled)
                        FocusStatusWidgetProvider.updateAll(context)
                        Toast.makeText(
                            context,
                            if (enabled) "Protection Guard resumed." else "All blocking & active lockouts paused.",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSelectProfile = { profile ->
                        store.applyFocusProfile(profile)
                        FocusStatusWidgetProvider.updateAll(context)
                        val msg = if (profile == FocusProfile.STUDY_DEEP_WORK) {
                            "Study Mode: Intent Pause + Velocity Guard ON"
                        } else {
                            "Profile: ${profile.label} (auto-toggles restored)"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    },
                    onStartPomodoro = { mins -> store.startPomodoro(mins) },
                    onCancelPomodoro = { store.cancelPomodoro() },
                    onRequestDeviceAdmin = {
                        adminLaunchElapsedMs = SystemClock.elapsedRealtime()
                        val msg = ProtectionHelpers.requestDeviceAdmin(context) { intent ->
                            deviceAdminLauncher.launch(intent)
                        }
                        if (!msg.startsWith("Opened")) {
                            adminHelpNote = msg
                        }
                    },
                    onOpenDeviceAdminHelp = { adminHelpNote = "" },
                    onRequestCooldown = { store.startUnlockCooldown() },
                    onCancelCooldown = { store.cancelUnlockCooldown() },
                    onOpenBoredomGate = { showBoredomGate = true },
                    onOpenTotpUnlock = { showTotpUnlock = true },
                    onOpenRecoveryKeyDialog = { showRecoveryUnlock = true },
                    onCloseMaintenance = { store.closeMaintenanceMode() },
                    onGoToUninstallTab = { currentTab = FocusTab.LOG },
                    onGoToArmorTab = { currentTab = FocusTab.ARMOR }
                )

                FocusTab.SCALPEL -> ScalpelRulesScreen(
                    config = ruleConfig,
                    rulesLocked = rulesLocked,
                    inspectorEnabled = inspectorEnabled,
                    lastNode = lastNode,
                    onConfigChange = { store.saveRuleConfig(it) },
                    onInspectorToggle = { store.setLiveNodeInspectorEnabled(it) },
                    onOpenAddCustomRule = { prefill -> customRulePrefill = true to prefill },
                    onExportRulePack = { exportRulePackLauncher.launch("focusscalpel-rules.json") },
                    onImportRulePack = { importRulePackLauncher.launch(arrayOf("application/json", "text/*")) },
                    onQuickLearnMessage = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                )

                FocusTab.ARMOR -> ArmorScreen(
                    strictArmed = strictArmed,
                    maintenanceActive = maintenanceActive,
                    tamperConfig = tamperConfig,
                    policy = policy,
                    schedule = schedule,
                    persistentNotifEnabled = persistentNotif,
                    onTamperConfigChange = { store.saveTamperGuardConfig(it) },
                    onPolicyChange = { store.saveUnlockPolicy(it) },
                    onScheduleChange = { store.saveFocusSchedule(it) },
                    onPersistentNotifChange = {
                        store.setPersistentNotificationEnabled(it)
                        NotificationHelper.updatePersistentGuardNotification(
                            context,
                            enabled = it,
                            strictArmed = strictArmed,
                            paused = !guardMasterEnabled
                        )
                    },
                    onOpenArmWizard = { showArmWizard = true },
                    onDisarmStrictMode = {
                        store.setStrictModeArmed(false)
                        store.closeMaintenanceMode()
                    },
                    onOpenBoredomGate = { showBoredomGate = true },
                    onOpenTotpSetup = { showTotpSetup = true },
                    onOpenTotpUnlock = { showTotpUnlock = true },
                    onOpenRecoveryKeyUnlock = { showRecoveryUnlock = true }
                )

                FocusTab.LOG -> AuditLogScreen(
                    logs = logs,
                    analytics = analytics,
                    canSafeUninstall = canSafeUninstall,
                    strictArmed = strictArmed,
                    onClearLogs = { store.clearLogs() },
                    onSafeUninstall = { ProtectionHelpers.uninstallSelf(context, store) }
                )
            }
        }
    }

    if (showArmWizard) {
        StrictModeArmWizardDialog(
            policy = policy,
            onDismiss = { showArmWizard = false },
            onConfirmArm = { updatedPolicy ->
                store.saveUnlockPolicy(updatedPolicy)
                store.setStrictModeArmed(true)
                store.closeMaintenanceMode()
                FocusStatusWidgetProvider.updateAll(context)
                showArmWizard = false
            }
        )
    }

    if (showRecoveryUnlock) {
        RecoveryKeyUnlockDialog(
            policy = policy,
            onDismiss = { showRecoveryUnlock = false },
            onUnlocked = {
                store.openMaintenanceMode("Master Recovery Key verified")
                showRecoveryUnlock = false
            }
        )
    }

    if (showBoredomGate) {
        BoredomGateDialog(
            challengeType = policy.boredomChallengeType,
            onDismiss = { showBoredomGate = false },
            onPassed = {
                store.openMaintenanceMode("Boredom Gate completed")
                showBoredomGate = false
            }
        )
    }

    if (showTotpSetup) {
        TotpSetupDialog(
            onDismiss = { showTotpSetup = false },
            onConfirmed = { secret ->
                store.saveUnlockPolicy(
                    policy.copy(totpEnabled = true, totpSecretBase32 = secret, totpConfirmed = true)
                )
                showTotpSetup = false
                Toast.makeText(context, "Offline TOTP Accountability Code enabled!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showTotpUnlock) {
        TotpUnlockDialog(
            secretBase32 = policy.totpSecretBase32,
            onDismiss = { showTotpUnlock = false },
            onUnlocked = {
                store.openMaintenanceMode("Accountability TOTP verified")
                showTotpUnlock = false
            }
        )
    }

    if (adminHelpNote != null) {
        DeviceAdminHelpDialog(
            diagnosticNote = adminHelpNote.orEmpty(),
            onDismiss = { adminHelpNote = null },
            onOpenDeviceAdminList = {
                val note = ProtectionHelpers.openDeviceAdminSettingsFallback(context)
                Toast.makeText(context, note, Toast.LENGTH_LONG).show()
                adminHelpNote = null
            },
            onOpenAppInfo = {
                ProtectionHelpers.openAppInfoSettings(context)
                adminHelpNote = null
            }
        )
    }

    if (customRulePrefill.first) {
        AddCustomRuleDialog(
            prefill = customRulePrefill.second,
            onDismiss = { customRulePrefill = false to null },
            onSave = { newRule ->
                store.saveRuleConfig(ruleConfig.copy(customRules = ruleConfig.customRules + newRule))
                customRulePrefill = false to null
            }
        )
    }
}
