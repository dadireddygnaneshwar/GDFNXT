package com.focusscalpel.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import com.focusscalpel.app.data.FocusStore
import com.focusscalpel.app.data.InspectedNodeSnapshot
import com.focusscalpel.app.ui.AddCustomRuleDialog
import com.focusscalpel.app.ui.ArmorScreen
import com.focusscalpel.app.ui.AuditLogScreen
import com.focusscalpel.app.ui.BoredomGateDialog
import com.focusscalpel.app.ui.FocusColors
import com.focusscalpel.app.ui.FocusScalpelTheme
import com.focusscalpel.app.ui.RecoveryKeyUnlockDialog
import com.focusscalpel.app.ui.ScalpelIcons
import com.focusscalpel.app.ui.ScalpelRulesScreen
import com.focusscalpel.app.ui.ShieldScreen
import com.focusscalpel.app.ui.StatusPill
import com.focusscalpel.app.ui.StrictModeArmWizardDialog
import com.focusscalpel.app.ui.TabularMonoStyle
import com.focusscalpel.app.util.NotificationHelper
import com.focusscalpel.app.util.ProtectionHelpers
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
    var customRulePrefill by remember { mutableStateOf<Pair<Boolean, InspectedNodeSnapshot?>>(false to null) }

    // Re-check permissions immediately on resume.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        store.tickMonotonicClock()
        resumeTick++
    }

    // 1-second UI ticker ONLY while a cooldown or maintenance timer is active (near-zero idle CPU).
    val isAnyTimerActive = remember(revision, resumeTick, secondTick) {
        store.loadClockState().isCooldownActive || store.getMaintenanceRemainingMs() > 0L
    }
    LaunchedEffect(isAnyTimerActive) {
        while (isAnyTimerActive) {
            delay(1_000L)
            val unlocked = store.tickMonotonicClock()
            if (unlocked) {
                NotificationHelper.postMaintenanceUnlockedNotification(context)
            }
            secondTick++
        }
    }

    val stateKey = Triple(revision, resumeTick, secondTick)
    val health = remember(resumeTick, revision) { ProtectionHelpers.checkHealth(context) }
    val ruleConfig = remember(revision) { store.loadRuleConfig() }
    val tamperConfig = remember(revision) { store.loadTamperGuardConfig() }
    val policy = remember(revision) { store.loadUnlockPolicy() }
    val strictArmed = remember(revision) { store.isStrictModeArmed() }
    val maintenanceActive = remember(stateKey) { store.isMaintenanceModeActive() }
    val maintenanceRemainingMs = remember(stateKey) { store.getMaintenanceRemainingMs() }
    val clockState = remember(stateKey) { store.loadClockState() }
    val inspectorEnabled = remember(revision) { store.isLiveNodeInspectorEnabled() }
    val persistentNotif = remember(revision) { store.isPersistentNotificationEnabled() }
    val lastNode = remember(revision) { store.lastInspectedNode }
    val todayBlocked = remember(revision) { store.getTodayBlockedCount() }
    val weekBlocked = remember(revision) { store.getWeekBlockedCount() }
    val tamperBlocked = remember(revision) { store.getTamperBlockedCount() }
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
                        Text(
                            "FocusScalpel",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = FocusColors.TextPrimary
                        )
                        Text(
                            "SURGICAL ANTI-DOOMSCROLL",
                            style = TabularMonoStyle.copy(
                                fontSize = 9.sp,
                                letterSpacing = 1.4.sp,
                                color = FocusColors.ShieldEmerald
                            )
                        )
                    }
                },
                actions = {
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        when {
                            maintenanceActive -> StatusPill("MAINTENANCE", FocusColors.SurgicalCyan)
                            strictArmed -> StatusPill("IRONCLAD", FocusColors.TamperRed)
                            health.accessibilityEnabled -> StatusPill("ACTIVE", FocusColors.ShieldEmerald)
                            else -> StatusPill("SETUP", FocusColors.StrictAmber)
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = FocusColors.ElevatedSlate,
                tonalElevation = 0.dp
            ) {
                FocusTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                modifier = Modifier.size(21.dp)
                            )
                        },
                        label = {
                            Text(tab.label, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        },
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                FocusTab.SHIELD -> ShieldScreen(
                    health = health,
                    strictArmed = strictArmed,
                    maintenanceActive = maintenanceActive,
                    maintenanceRemainingMs = maintenanceRemainingMs,
                    clockState = clockState,
                    policy = policy,
                    todayBlocked = todayBlocked,
                    weekBlocked = weekBlocked,
                    tamperBlocked = tamperBlocked,
                    onRequestCooldown = { store.startUnlockCooldown() },
                    onCancelCooldown = { store.cancelUnlockCooldown() },
                    onOpenBoredomGate = { showBoredomGate = true },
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
                    onOpenAddCustomRule = { prefill -> customRulePrefill = true to prefill }
                )

                FocusTab.ARMOR -> ArmorScreen(
                    strictArmed = strictArmed,
                    maintenanceActive = maintenanceActive,
                    tamperConfig = tamperConfig,
                    policy = policy,
                    persistentNotifEnabled = persistentNotif,
                    onTamperConfigChange = { store.saveTamperGuardConfig(it) },
                    onPolicyChange = { store.saveUnlockPolicy(it) },
                    onPersistentNotifChange = {
                        store.setPersistentNotificationEnabled(it)
                        NotificationHelper.updatePersistentGuardNotification(context, it, strictArmed)
                    },
                    onOpenArmWizard = { showArmWizard = true },
                    onDisarmStrictMode = {
                        store.setStrictModeArmed(false)
                        store.closeMaintenanceMode()
                    },
                    onOpenBoredomGate = { showBoredomGate = true },
                    onOpenRecoveryKeyUnlock = { showRecoveryUnlock = true }
                )

                FocusTab.LOG -> AuditLogScreen(
                    logs = logs,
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
