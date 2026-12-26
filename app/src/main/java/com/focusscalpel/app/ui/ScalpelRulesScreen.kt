package com.focusscalpel.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusscalpel.app.core.CustomBlockRule
import com.focusscalpel.app.core.RuleConfig
import com.focusscalpel.app.data.InspectedNodeSnapshot

@Composable
fun ScalpelRulesScreen(
    config: RuleConfig,
    rulesLocked: Boolean,
    inspectorEnabled: Boolean,
    lastNode: InspectedNodeSnapshot?,
    onConfigChange: (RuleConfig) -> Unit,
    onInspectorToggle: (Boolean) -> Unit,
    onOpenAddCustomRule: (prefill: InspectedNodeSnapshot?) -> Unit
) {
    var extraPkgInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        if (rulesLocked) {
            InstrumentCard(borderColor = FocusColors.StrictAmber.copy(alpha = 0.65f)) {
                Text(
                    "Rules Protected by Strict Mode",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = FocusColors.StrictAmber
                )
                Text(
                    "Enter Safe Maintenance Mode to disable active rules. You can still tighten protection or add custom rules anytime.",
                    fontSize = 11.sp,
                    color = FocusColors.TextSecondary
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        SectionHeader("YouTube Surgical Rules", FocusColors.ShieldEmerald)
        InstrumentCard {
            ToggleRow(
                title = "Block YouTube Shorts",
                subtitle = "Blocks Shorts player & Shorts tab while preserving Search, long-form lectures, Subscriptions & Playlists.",
                checked = config.blockYouTubeShorts,
                enabled = !rulesLocked || !config.blockYouTubeShorts,
                onCheckedChange = { onConfigChange(config.copy(blockYouTubeShorts = it)) }
            )
            ToggleRow(
                title = "Redirect Shorts Shelf Taps",
                subtitle = "Intercepts taps on Shorts thumbnails inside Home or Search results.",
                checked = config.blockYouTubeShortsShelf,
                enabled = !rulesLocked || !config.blockYouTubeShortsShelf,
                onCheckedChange = { onConfigChange(config.copy(blockYouTubeShortsShelf = it)) }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Extra / Patched YouTube Packages (e.g., ReVanced)",
                fontSize = 12.sp,
                color = FocusColors.TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = extraPkgInput,
                    onValueChange = { extraPkgInput = it },
                    placeholder = { Text("app.revanced.android.youtube", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val trimmed = extraPkgInput.trim()
                        if (trimmed.contains('.')) {
                            onConfigChange(config.copy(extraYouTubePackages = config.extraYouTubePackages + trimmed))
                            extraPkgInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan)
                ) {
                    Text("Add", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold)
                }
            }
            if (config.extraYouTubePackages.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                config.extraYouTubePackages.forEach { pkg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(pkg, style = TabularMonoStyle.copy(fontSize = 11.sp, color = FocusColors.TextPrimary))
                        if (!rulesLocked) {
                            IconButton(
                                onClick = {
                                    onConfigChange(config.copy(extraYouTubePackages = config.extraYouTubePackages - pkg))
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(ScalpelIcons.Trash, "Remove", tint = FocusColors.TamperRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        SectionHeader("Instagram Surgical Rules", FocusColors.ShieldEmerald)
        InstrumentCard {
            ToggleRow(
                title = "Block Reels Tab & Viewer",
                subtitle = "Direct Messages, chat replies, and Profile pages stay 100% usable.",
                checked = config.blockInstagramReels,
                enabled = !rulesLocked || !config.blockInstagramReels,
                onCheckedChange = { onConfigChange(config.copy(blockInstagramReels = it)) }
            )
            ToggleRow(
                title = "Block Explore Grid (Keep Search)",
                subtitle = "Redirects Explore discovery feed unless you are actively typing in the Search box.",
                checked = config.blockInstagramExplore,
                enabled = !rulesLocked || !config.blockInstagramExplore,
                onCheckedChange = { onConfigChange(config.copy(blockInstagramExplore = it)) }
            )
            ToggleRow(
                title = "Block Stories Viewer (Optional)",
                subtitle = "OFF by default. Turn on to redirect full-screen Stories viewer.",
                checked = config.blockInstagramStories,
                enabled = !rulesLocked || !config.blockInstagramStories,
                accentColor = FocusColors.StrictAmber,
                onCheckedChange = { onConfigChange(config.copy(blockInstagramStories = it)) }
            )
        }

        SectionHeader("Browsers & Other Apps", FocusColors.ShieldEmerald)
        InstrumentCard {
            ToggleRow(
                title = "Browser Shorts & Reels URLs",
                subtitle = "Chrome, Brave, Firefox, Edge, Samsung, Kiwi. Normal youtube.com/watch?v= stays allowed.",
                checked = config.blockBrowserShortsUrls,
                enabled = !rulesLocked || !config.blockBrowserShortsUrls,
                onCheckedChange = { onConfigChange(config.copy(blockBrowserShortsUrls = it)) }
            )
            ToggleRow(
                title = "Facebook Reels",
                subtitle = "Keeps Marketplace, Groups, and Messenger untouched.",
                checked = config.blockFacebookReels,
                enabled = !rulesLocked || !config.blockFacebookReels,
                onCheckedChange = { onConfigChange(config.copy(blockFacebookReels = it)) }
            )
            ToggleRow(
                title = "Snapchat Spotlight",
                subtitle = "Keeps Chat and Camera untouched.",
                checked = config.blockSnapchatSpotlight,
                enabled = !rulesLocked || !config.blockSnapchatSpotlight,
                onCheckedChange = { onConfigChange(config.copy(blockSnapchatSpotlight = it)) }
            )
        }

        SectionHeader("Mindful Pre-Entry Pause", FocusColors.SurgicalCyan)
        InstrumentCard {
            ToggleRow(
                title = "5-Second Intent Check",
                subtitle = "Shows \"What are you opening this app to find?\" with a 15-minute grace session after confirming.",
                checked = config.intentCheckEnabled,
                enabled = !rulesLocked || !config.intentCheckEnabled,
                accentColor = FocusColors.SurgicalCyan,
                onCheckedChange = { onConfigChange(config.copy(intentCheckEnabled = it)) }
            )
        }

        SectionHeader("Live Node Inspector & Custom Rules", FocusColors.SurgicalCyan)
        InstrumentCard(borderColor = if (inspectorEnabled) FocusColors.SurgicalCyan else FocusColors.Border) {
            ToggleRow(
                title = "Floating Node Inspector Pill",
                subtitle = "Shows current package, resource ID & text when tapping views in any app. Off when done.",
                checked = inspectorEnabled,
                accentColor = FocusColors.SurgicalCyan,
                onCheckedChange = onInspectorToggle
            )
            if (lastNode != null) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = FocusColors.OledBlack,
                    border = BorderStroke(1.dp, FocusColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "Last Captured Node",
                            fontSize = 10.sp,
                            color = FocusColors.SurgicalCyan,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "pkg: ${lastNode.packageName}\nid: ${lastNode.viewId.ifBlank { "(none)" }}\ntxt: ${lastNode.contentDescription.ifBlank { lastNode.text }.ifBlank { "(none)" }}",
                            style = TabularMonoStyle.copy(fontSize = 11.sp, color = FocusColors.TextPrimary)
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { onOpenAddCustomRule(lastNode) },
                            border = BorderStroke(1.dp, FocusColors.SurgicalCyan)
                        ) {
                            Text("Create Rule from Node", color = FocusColors.SurgicalCyan, fontSize = 11.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { onOpenAddCustomRule(null) },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.SurgicalCyan),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(ScalpelIcons.Plus, null, tint = FocusColors.OledBlack, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Custom Block Rule", color = FocusColors.OledBlack, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }

            if (config.customRules.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                config.customRules.forEach { rule ->
                    CustomRuleRow(
                        rule = rule,
                        locked = rulesLocked,
                        onToggle = { enabled ->
                            val updated = config.customRules.map {
                                if (it.id == rule.id) it.copy(enabled = enabled) else it
                            }
                            onConfigChange(config.copy(customRules = updated))
                        },
                        onDelete = {
                            onConfigChange(config.copy(customRules = config.customRules.filterNot { it.id == rule.id }))
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
private fun CustomRuleRow(
    rule: CustomBlockRule,
    locked: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FocusColors.OledBlack,
        border = BorderStroke(1.dp, FocusColors.Border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(rule.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = FocusColors.TextPrimary)
                Text(
                    buildString {
                        append(rule.packageName)
                        if (rule.viewIdContains.isNotBlank()) append(" • id:${rule.viewIdContains}")
                        if (rule.textOrDescContains.isNotBlank()) append(" • txt:${rule.textOrDescContains}")
                    },
                    style = TabularMonoStyle.copy(fontSize = 10.sp, color = FocusColors.TextSecondary)
                )
            }
            Switch(
                checked = rule.enabled,
                enabled = !locked || !rule.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = FocusColors.OledBlack,
                    checkedTrackColor = FocusColors.SurgicalCyan
                )
            )
            if (!locked) {
                IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                    Icon(ScalpelIcons.Trash, "Delete rule", tint = FocusColors.TamperRed, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}
