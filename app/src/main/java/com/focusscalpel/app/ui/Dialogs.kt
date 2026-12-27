package com.focusscalpel.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.BoredomChallengeType
import com.focusscalpel.app.core.BoredomGateValidator
import com.focusscalpel.app.core.CustomBlockRule
import com.focusscalpel.app.core.RecoveryKeyManager
import com.focusscalpel.app.core.TranscriptionState
import com.focusscalpel.app.core.UnlockPolicyConfig
import com.focusscalpel.app.core.UnlockPolicyEngine
import com.focusscalpel.app.data.InspectedNodeSnapshot
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private object DisabledTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden
    override fun hide() {}
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {}
}

/**
 * Guided Strict Mode Arming Wizard.
 * Forces the user to confirm an offline Master Recovery Key (salted SHA-256 stored only)
 * AND at least one Safe Unlock condition before arming Ironclad Anti-Deletion Mode.
 */
@Composable
fun StrictModeArmWizardDialog(
    policy: UnlockPolicyConfig,
    onDismiss: () -> Unit,
    onConfirmArm: (updatedPolicy: UnlockPolicyConfig) -> Unit
) {
    val generatedKey = remember { RecoveryKeyManager.generateKey() }
    val generatedSalt = remember { RecoveryKeyManager.generateSaltHex() }
    var savedChecked by remember { mutableStateOf(false) }

    val candidatePolicy = remember(policy, savedChecked, generatedKey, generatedSalt) {
        policy.copy(
            recoveryKeySaltHex = generatedSalt,
            recoveryKeyHashHex = RecoveryKeyManager.hashKey(generatedKey, generatedSalt),
            recoveryKeyConfirmed = savedChecked
        )
    }
    val validation = remember(candidatePolicy) {
        UnlockPolicyEngine.validateCanArmStrictMode(candidatePolicy)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        titleContentColor = FocusColors.TextPrimary,
        title = {
            Text("Arm Ironclad Strict Mode", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Write down or store this one-time offline Master Recovery Key on your PC or with a trusted friend. Only its salted SHA-256 hash is kept on this device.",
                    fontSize = 12.sp,
                    color = FocusColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = FocusColors.OledBlack,
                    border = BorderStroke(1.dp, FocusColors.SurgicalCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = generatedKey,
                        style = TabularMonoStyle.copy(
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            color = FocusColors.SurgicalCyan
                        ),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = savedChecked,
                        onCheckedChange = { savedChecked = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = FocusColors.ShieldEmerald,
                            checkmarkColor = FocusColors.OledBlack
                        )
                    )
                    Text(
                        "I saved this Master Recovery Key offline. I understand it will NOT be shown again.",
                        fontSize = 12.sp,
                        color = FocusColors.TextPrimary
                    )
                }
                if (validation.reasons.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    validation.reasons.forEach { reason ->
                        Text("• $reason", fontSize = 11.sp, color = FocusColors.StrictAmber)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmArm(candidatePolicy) },
                enabled = validation.canArm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FocusColors.ShieldEmerald,
                    disabledContainerColor = FocusColors.SlateHover
                )
            ) {
                Text("Arm Strict Mode", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        }
    )
}

@Composable
fun RecoveryKeyUnlockDialog(
    policy: UnlockPolicyConfig,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = { Text("Enter Master Recovery Key", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text(
                    "Offline salted SHA-256 verification. Unlocks Safe Maintenance Mode for 15 minutes.",
                    fontSize = 12.sp,
                    color = FocusColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it.uppercase()
                        errorMsg = null
                    },
                    placeholder = { Text("XXXX-XXXX-XXXX-XXXX", style = TabularMonoStyle) },
                    singleLine = true,
                    textStyle = TabularMonoStyle.copy(fontSize = 15.sp, color = FocusColors.TextPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMsg!!, fontSize = 11.sp, color = FocusColors.TamperRed)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ok = RecoveryKeyManager.verifyKey(
                        candidateRaw = input,
                        saltHex = policy.recoveryKeySaltHex,
                        storedHashHex = policy.recoveryKeyHashHex
                    )
                    if (ok) {
                        onUnlocked()
                    } else {
                        errorMsg = "Key does not match stored SHA-256 hash."
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan)
            ) {
                Text("Unlock", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        }
    )
}

@Composable
fun BoredomGateDialog(
    challengeType: BoredomChallengeType,
    onDismiss: () -> Unit,
    onPassed: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = {
            Text(
                if (challengeType == BoredomChallengeType.HASH_TRANSCRIPTION) {
                    "Boredom Gate • 64-Char Hash"
                } else {
                    "Boredom Gate • 90s Focus Hold"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            if (challengeType == BoredomChallengeType.HASH_TRANSCRIPTION) {
                HashTranscriptionChallenge(onPassed = onPassed)
            } else {
                ContinuousHoldChallenge(onPassed = onPassed)
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel (Keep Guarding)", color = FocusColors.ShieldEmerald)
            }
        }
    )
}

@Composable
private fun HashTranscriptionChallenge(onPassed: () -> Unit) {
    var state by remember {
        mutableStateOf(TranscriptionState(target = BoredomGateValidator.generateChallenge()))
    }
    var typed by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("Type accurately. Paste disabled. 3 mistakes regenerates.") }

    Column {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = FocusColors.OledBlack,
            border = BorderStroke(1.dp, FocusColors.StrictAmber),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = state.target,
                style = TabularMonoStyle.copy(
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = FocusColors.StrictAmber,
                    letterSpacing = 0.6.sp
                ),
                modifier = Modifier.padding(10.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Mistakes: ${state.mistakes}/${BoredomGateValidator.MAX_MISTAKES_BEFORE_REGEN} • Typed: ${typed.length}/${state.target.length}",
            style = TabularMonoStyle.copy(fontSize = 11.sp, color = FocusColors.TextSecondary)
        )
        Spacer(Modifier.height(6.dp))
        CompositionLocalProvider(LocalTextToolbar provides DisabledTextToolbar) {
            OutlinedTextField(
                value = typed,
                onValueChange = { next ->
                    val jump = next.length - typed.length
                    if (jump > 2) {
                        // Reject pasted bulk input as a mistake.
                        state = BoredomGateValidator.submitTranscription(state, next, pasteDetected = true)
                        typed = ""
                        feedback = "Paste detected! Mistake logged."
                    } else {
                        typed = next
                    }
                },
                placeholder = { Text("Type exact case-sensitive string…", fontSize = 11.sp) },
                textStyle = TabularMonoStyle.copy(fontSize = 12.sp, color = FocusColors.TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Manual transcription input" }
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(feedback, fontSize = 11.sp, color = FocusColors.TextSecondary)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val nextState = BoredomGateValidator.submitTranscription(state, typed)
                if (nextState.solved) {
                    onPassed()
                } else if (nextState.regeneratedCount > state.regeneratedCount) {
                    state = nextState
                    typed = ""
                    feedback = "3 mistakes reached — fresh 64-character challenge generated."
                } else {
                    state = nextState
                    feedback = "Mismatch. Check capitalization and try again."
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = FocusColors.StrictAmber),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Verify & Unlock", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ContinuousHoldChallenge(onPassed: () -> Unit) {
    var holding by remember { mutableStateOf(false) }
    var heldMs by remember { mutableLongStateOf(0L) }
    val progress = BoredomGateValidator.holdProgress(heldMs)
    val driftAngle = (heldMs / 1000f) * 0.7f
    val driftX = if (holding) (sin(driftAngle) * 26f).roundToInt() else 0
    val driftY = if (holding) (cos(driftAngle * 0.8f) * 18f).roundToInt() else 0

    LaunchedEffect(holding) {
        if (!holding) {
            heldMs = 0L
            return@LaunchedEffect
        }
        val tick = 100L
        while (holding) {
            delay(tick)
            heldMs += tick
            if (BoredomGateValidator.isHoldComplete(heldMs)) {
                holding = false
                onPassed()
                return@LaunchedEffect
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Press and hold the drifting ring for 90 unbroken seconds. Lifting resets to 0.",
            fontSize = 12.sp,
            color = FocusColors.TextSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "${(heldMs / 1000L).toString().padStart(2, '0')}s / 90s",
            style = TabularMonoStyle.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = if (holding) FocusColors.StrictAmber else FocusColors.TextPrimary
            )
        )
        Spacer(Modifier.height(14.dp))
        Box(
            modifier = Modifier
                .size(160.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(128.dp)) {
                drawArc(
                    color = FocusColors.Border,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = 8.dp.toPx())
                )
                drawArc(
                    color = FocusColors.StrictAmber,
                    startAngle = -90f,
                    sweepAngle = progress * 360f,
                    useCenter = false,
                    style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            Box(
                modifier = Modifier
                    .offset { IntOffset(driftX, driftY) }
                    .size(82.dp)
                    .background(
                        color = if (holding) FocusColors.StrictAmber else FocusColors.OledBlack,
                        shape = CircleShape
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            holding = true
                            waitForUpOrCancellation()
                            holding = false
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (holding) "HOLD" else "PRESS",
                    style = TabularMonoStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (holding) FocusColors.OledBlack else FocusColors.StrictAmber
                    )
                )
            }
        }
    }
}

@Composable
fun AddCustomRuleDialog(
    prefill: InspectedNodeSnapshot?,
    onDismiss: () -> Unit,
    onSave: (CustomBlockRule) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf(prefill?.packageName.orEmpty()) }
    var viewId by remember { mutableStateOf(prefill?.viewId?.substringAfter(":id/", prefill.viewId).orEmpty()) }
    var textMatch by remember {
        mutableStateOf(prefill?.contentDescription?.ifBlank { prefill.text }.orEmpty())
    }
    var escapeTab by remember { mutableStateOf("Home") }
    var requireSelected by remember { mutableStateOf(prefill?.isSelected ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = { Text("Add Custom Block Rule", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Rule label") },
                    placeholder = { Text("e.g., Reddit Popular Feed") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pkg,
                    onValueChange = { pkg = it },
                    label = { Text("Package name") },
                    placeholder = { Text("com.example.app") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = viewId,
                    onValueChange = { viewId = it },
                    label = { Text("View ID contains (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = textMatch,
                    onValueChange = { textMatch = it },
                    label = { Text("Text or Description contains (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = escapeTab,
                    onValueChange = { escapeTab = it },
                    label = { Text("Escape nav tab (blank = Back)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = requireSelected,
                        onCheckedChange = { requireSelected = it }
                    )
                    Text("Match only when node isSelected == true", fontSize = 12.sp, color = FocusColors.TextSecondary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedPkg = pkg.trim()
                    if (trimmedPkg.isNotEmpty() && (viewId.isNotBlank() || textMatch.isNotBlank())) {
                        onSave(
                            CustomBlockRule(
                                id = UUID.randomUUID().toString().take(8),
                                label = label.trim().ifBlank { trimmedPkg },
                                packageName = trimmedPkg,
                                viewIdContains = viewId.trim(),
                                textOrDescContains = textMatch.trim(),
                                requireSelected = requireSelected,
                                escapeNavTarget = escapeTab.trim(),
                                enabled = true
                            )
                        )
                    }
                },
                enabled = pkg.isNotBlank() && (viewId.isNotBlank() || textMatch.isNotBlank()),
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan)
            ) {
                Text("Save Rule", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        }
    )
}

@Composable
fun TotpSetupDialog(
    onDismiss: () -> Unit,
    onConfirmed: (secretBase32: String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val secret = remember { com.focusscalpel.app.core.TotpEngine.generateSecretBase32() }
    val uri = remember(secret) { com.focusscalpel.app.core.TotpEngine.buildOtpAuthUri(secret) }
    var testCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = { Text("Setup Offline TOTP Code", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Give this secret to a trusted friend or store it in a separate authenticator app (Google Authenticator / Aegis / KeePass). 100% offline RFC 6238 — zero internet needed.",
                    fontSize = 12.sp,
                    color = FocusColors.TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = FocusColors.OledBlack,
                    border = BorderStroke(1.dp, FocusColors.ShieldEmerald),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = com.focusscalpel.app.core.TotpEngine.formatSecretGrouped(secret),
                        style = TabularMonoStyle.copy(fontSize = 13.sp, color = FocusColors.ShieldEmerald),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val cb = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cb?.setPrimaryClip(android.content.ClipData.newPlainText("FocusScalpel TOTP URI", uri))
                    },
                    border = BorderStroke(1.dp, FocusColors.SurgicalCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Copy otpauth:// URI", color = FocusColors.SurgicalCyan, fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = testCode,
                    onValueChange = {
                        testCode = it.filter { ch -> ch.isDigit() }.take(6)
                        errorMsg = null
                    },
                    label = { Text("Verify 6-digit code from partner app") },
                    singleLine = true,
                    textStyle = TabularMonoStyle.copy(fontSize = 16.sp, color = FocusColors.TextPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(errorMsg!!, fontSize = 11.sp, color = FocusColors.TamperRed)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ok = com.focusscalpel.app.core.TotpEngine.verifyCode(
                        secretBase32 = secret,
                        candidateCode = testCode,
                        epochSeconds = System.currentTimeMillis() / 1000L
                    )
                    if (ok) onConfirmed(secret)
                    else errorMsg = "Code mismatch — check device clock and secret."
                },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.ShieldEmerald)
            ) {
                Text("Enable TOTP", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = FocusColors.TextSecondary) }
        }
    )
}

@Composable
fun TotpUnlockDialog(
    secretBase32: String,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit
) {
    var code by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = { Text("Accountability TOTP Unlock", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column {
                Text("Enter the current 6-digit RFC 6238 code to open 15-minute Safe Maintenance Mode.", fontSize = 12.sp, color = FocusColors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.filter { ch -> ch.isDigit() }.take(6)
                        errorMsg = null
                    },
                    placeholder = { Text("000000", style = TabularMonoStyle) },
                    singleLine = true,
                    textStyle = TabularMonoStyle.copy(fontSize = 20.sp, letterSpacing = 4.sp, color = FocusColors.TextPrimary),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMsg!!, fontSize = 11.sp, color = FocusColors.TamperRed)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ok = com.focusscalpel.app.core.TotpEngine.verifyCode(
                        secretBase32 = secretBase32,
                        candidateCode = code,
                        epochSeconds = System.currentTimeMillis() / 1000L
                    )
                    if (ok) onUnlocked()
                    else errorMsg = "Invalid or expired 6-digit code."
                },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.ShieldEmerald)
            ) {
                Text("Unlock", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = FocusColors.TextSecondary) }
        }
    )
}

@Composable
fun DeviceAdminHelpDialog(
    diagnosticNote: String,
    onDismiss: () -> Unit,
    onOpenDeviceAdminList: () -> Unit,
    onOpenAppInfo: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.ElevatedSlate,
        title = { Text("Enable Device Admin Lock", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (diagnosticNote.isNotBlank()) {
                    Text(diagnosticNote, fontSize = 12.sp, color = FocusColors.StrictAmber)
                }
                Text(
                    "Some phones (OPPO/Realme/OnePlus ColorOS, Xiaomi HyperOS, Vivo) block direct pop-ups for Device Admin or sideloaded apps. Use either path below:",
                    fontSize = 12.sp,
                    color = FocusColors.TextSecondary
                )
                Text(
                    "1. Open 'Device admin apps' below → tap FocusScalpel → Activate.\n2. If greyed out (Android 13+), open App Info → ⋮ → 'Allow restricted settings', then retry.\n3. ADB option (PC): adb shell dpm set-active-admin com.focusscalpel.app/.admin.FocusDeviceAdminReceiver",
                    style = TabularMonoStyle.copy(fontSize = 11.sp, color = FocusColors.TextPrimary, lineHeight = 16.sp)
                )
                Button(
                    onClick = onOpenDeviceAdminList,
                    colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Device Admin List", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onOpenAppInfo,
                    border = BorderStroke(1.dp, FocusColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open App Info (Restricted Settings)", color = FocusColors.TextPrimary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = FocusColors.TextSecondary) }
        }
    )
}
