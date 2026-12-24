package com.stardive.android.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stardive.android.BuildConfig
import com.stardive.android.data.KeyProvider
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveGreen
import com.stardive.android.ui.theme.StardiveIndigo
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    controller: SessionController,
    onBack: () -> Unit,
    onOpenKeyEditor: (KeyProvider) -> Unit,
    onOpenActionPicker: () -> Unit,
    onOpenRecentTaps: () -> Unit,
) {
    val context = LocalContext.current
    val skipCountdowns by controller.skipActionCountdowns.collectAsState()
    val turboMode by controller.turboMode.collectAsState()
    val memoryEnabled by controller.memoryEnabled.collectAsState()
    val memoryEntries by controller.memoryEntries.collectAsState()
    val a11yConnected by controller.accessibilityConnected.collectAsState()
    val hasOverlay = remember(a11yConnected) { Settings.canDrawOverlays(context) }
    val ignoringBattery = remember(a11yConnected) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    var showCountdownWarning by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = onBack) {
                        Text("Done", color = StardiveBlue, fontWeight = FontWeight.SemiBold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StardiveBackground,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Permissions section (Android-native!)
            SectionBlock(
                title = "Android Setup",
                footer = "Stardive uses Android Accessibility to read & tap the screen directly on your phone — no Mac or PC runner needed.",
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Column {
                        PermissionRow(
                            icon = Icons.Filled.TouchApp,
                            tint = StardiveBlue,
                            title = "Accessibility Service",
                            subtitle = "Reads screen & performs taps/typing",
                            enabled = a11yConnected,
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                        )
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(start = 62.dp))
                        PermissionRow(
                            icon = Icons.Filled.Layers,
                            tint = StardiveIndigo,
                            title = "Floating Pill Overlay",
                            subtitle = "Dynamic Island status pill over apps",
                            enabled = hasOverlay,
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                context.startActivity(intent)
                            },
                        )
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(start = 62.dp))
                        PermissionRow(
                            icon = Icons.Filled.BatteryChargingFull,
                            tint = StardiveGreen,
                            title = "Keep Running in Background",
                            subtitle = "Disable battery limits so Stardive stays online",
                            enabled = ignoringBattery,
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                runCatching { context.startActivity(intent) }
                                    .onFailure {
                                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                    }
                            },
                        )
                    }
                }
            }

            // API Keys section
            SectionBlock(
                title = "API Keys",
                footer = "Keys are encrypted in Android Keystore on this device.",
                footerIcon = Icons.Filled.Lock,
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Column {
                        ProviderRow(
                            provider = KeyProvider.OPEN_ROUTER,
                            icon = Icons.Filled.AltRoute,
                            tint = StardiveBlue,
                            subtitle = "Actions and voice input",
                            saved = controller.hasOpenRouterKey(),
                            onClick = { onOpenKeyEditor(KeyProvider.OPEN_ROUTER) },
                        )
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(start = 62.dp))
                        ProviderRow(
                            provider = KeyProvider.SONIOX,
                            icon = Icons.Filled.GraphicEq,
                            tint = StardiveIndigo,
                            subtitle = "Optional live transcription",
                            saved = controller.hasSonioxKey(),
                            onClick = { onOpenKeyEditor(KeyProvider.SONIOX) },
                        )
                    }
                }
            }

            // Models section
            SectionBlock(title = "Models") {
                ModelPickersCard(
                    controller = controller,
                    enabled = controller.canConfigure,
                    onOpenActionPicker = onOpenActionPicker,
                )
            }

            // Speed section
            val mirrorEnabled by controller.mirrorEnabled.collectAsState()
            SectionBlock(
                title = "Speed",
                footer = "Live Screen Mirroring streams your entire screen continuously into memory via MediaProjection so actions grab the latest frame in <1ms instead of taking slow screenshots.",
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Live Screen Mirroring",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                )
                                Text(
                                    text = "No screenshots — continuous live feed",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StardiveTextSecondary,
                                )
                            }
                            Switch(
                                checked = mirrorEnabled,
                                onCheckedChange = { controller.setMirrorEnabled(it) },
                            )
                        }
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(horizontal = 16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Turbo Mode (Instant Actions)",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                )
                                Text(
                                    text = "Fastest 640px stream + instant fallbacks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StardiveTextSecondary,
                                )
                            }
                            Switch(
                                checked = turboMode,
                                onCheckedChange = { controller.setTurboMode(it) },
                            )
                        }
                        val cursorEnabled by controller.cursorEnabled.collectAsState()
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(horizontal = 16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Show AI Cursor",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                )
                                Text(
                                    text = "Live pointer, click ripple & swipe trail",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StardiveTextSecondary,
                                )
                            }
                            Switch(
                                checked = cursorEnabled,
                                onCheckedChange = { controller.setCursorEnabled(it) },
                            )
                        }
                    }
                }
            }

            // Safety section
            SectionBlock(
                title = "Safety",
                footer = if (skipCountdowns) {
                    "Actions run without a countdown. Turn this off to restore the time to cancel."
                } else {
                    "By default, Stardive gives you three seconds to cancel actions it identifies as risky."
                },
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Skip action countdowns",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = skipCountdowns,
                            onCheckedChange = { wantSkip ->
                                if (wantSkip) showCountdownWarning = true
                                else controller.setSkipActionCountdowns(false)
                            },
                        )
                    }
                }
            }

            // Diagnostics section
            val diagLogs by controller.diagLogs.collectAsState()
            val errorCount = remember(diagLogs) { diagLogs.count { com.stardive.android.accessibility.DiagLog.isErrorLine(it) } }
            SectionBlock(
                title = "Diagnostics",
                footer = "View, filter, copy, or export a .txt log report of everything happening inside Stardive (including crashes & errors).",
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenRecentTaps)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Live Logs & Diagnostics",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                            )
                            Text(
                                text = if (errorCount > 0) "${diagLogs.size} logs · $errorCount errors" else "${diagLogs.size} logs · Share or copy report",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (errorCount > 0) StardiveRed else StardiveTextSecondary,
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = StardiveTextSecondary,
                        )
                    }
                }
            }

            // Conversation Memory section
            SectionBlock(
                title = "Conversation Memory",
                footer = "Stardive saves your recent commands and outcomes locally so it remembers where you left off even after you tap Stop or reopen the app.",
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(StardiveIndigo),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.History, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Remember conversation",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                )
                                Text(
                                    text = if (memoryEntries.isEmpty()) "No saved turns yet" else "${memoryEntries.size} saved turns on device",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StardiveTextSecondary,
                                )
                            }
                            Switch(
                                checked = memoryEnabled,
                                onCheckedChange = { controller.setMemoryEnabled(it) },
                            )
                        }
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(start = 62.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = memoryEntries.isNotEmpty()) { controller.clearMemory() }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Clear memory",
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (memoryEntries.isNotEmpty()) StardiveRed else StardiveTextSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${memoryEntries.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StardiveTextSecondary,
                            )
                        }
                    }
                }
            }

            // About / Developer section
            SectionBlock(title = "About") {
                Surface(shape = RoundedCornerShape(16.dp), color = StardiveCard) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(StardiveBlue),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Developer",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StardiveTextSecondary,
                                )
                                Text(
                                    text = "Pawan Kumar Bhagaus",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(start = 62.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Version",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StardiveTextSecondary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showCountdownWarning) {
        AlertDialog(
            onDismissRequest = { showCountdownWarning = false },
            title = { Text("Skip action countdowns?") },
            text = {
                Text("Stardive can send messages, post, make payments, or delete items immediately, even if it misunderstands you. You won't have time to cancel. This stays on until you turn it off.")
            },
            confirmButton = {
                TextButton(onClick = {
                    controller.setSkipActionCountdowns(true)
                    showCountdownWarning = false
                }) {
                    Text("Skip Countdowns", color = StardiveRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCountdownWarning = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SectionBlock(
    title: String,
    footer: String? = null,
    footerIcon: ImageVector? = null,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = StardiveTextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        content()
        if (footer != null) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (footerIcon != null) {
                    Icon(
                        imageVector = footerIcon,
                        contentDescription = null,
                        tint = StardiveTextSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = StardiveTextSecondary,
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StardiveTextSecondary)
        }
        if (enabled) {
            Icon(Icons.Filled.CheckCircle, contentDescription = "Enabled", tint = StardiveGreen, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("On", style = MaterialTheme.typography.bodySmall, color = StardiveGreen)
        } else {
            Text("Enable", style = MaterialTheme.typography.bodyMedium, color = StardiveBlue)
        }
    }
}

@Composable
private fun ProviderRow(
    provider: KeyProvider,
    icon: ImageVector,
    tint: Color,
    subtitle: String,
    saved: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(tint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(provider.title, style = MaterialTheme.typography.bodyLarge, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = StardiveTextSecondary)
        }
        if (saved) {
            Icon(Icons.Filled.CheckCircle, contentDescription = "Saved", tint = StardiveGreen, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Saved", style = MaterialTheme.typography.bodySmall, color = StardiveGreen)
        } else {
            Text("Add", style = MaterialTheme.typography.bodyMedium, color = StardiveBlue)
        }
    }
}
