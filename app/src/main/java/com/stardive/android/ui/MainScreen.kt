package com.stardive.android.ui

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stardive.android.BuildConfig
import com.stardive.android.accessibility.DiagLog
import com.stardive.android.data.ActionChoice
import com.stardive.android.data.SessionController
import com.stardive.android.data.VoiceChoice
import com.stardive.android.speech.OpenRouterSpeechRecognizer
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveBorder
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveCardElevated
import com.stardive.android.ui.theme.StardiveCyan
import com.stardive.android.ui.theme.StardiveGreen
import com.stardive.android.ui.theme.StardiveIndigo
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveTextPrimary
import com.stardive.android.ui.theme.StardiveTextSecondary

@Composable
fun MainScreen(
    controller: SessionController,
    onOpenSettings: () -> Unit,
    onOpenLogs: () -> Unit = {},
    onOpenActionPicker: () -> Unit,
    onTalkClicked: () -> Unit,
) {
    val context = LocalContext.current
    val isRunning by controller.isRunning.collectAsState()
    val isStarting by controller.isStarting.collectAsState()
    val isStopping by controller.isStopping.collectAsState()
    val label by controller.label.collectAsState()
    val heard by controller.heard.collectAsState()
    val utterances by controller.utterances.collectAsState()
    val level by controller.level.collectAsState()
    val problem by controller.problem.collectAsState()
    val a11yConnected by controller.accessibilityConnected.collectAsState()
    val latencyBadge by controller.lastLatencyBadge.collectAsState()
    val turboMode by controller.turboMode.collectAsState()
    val isMirroring by controller.isMirroring.collectAsState()
    val mirrorFrames by controller.mirrorFrameCount.collectAsState()
    val diagLogs by controller.diagLogs.collectAsState()
    val memoryEntries by controller.memoryEntries.collectAsState()
    val activeTask by controller.activeTaskState.collectAsState()
    val canRollback by controller.canRollback.collectAsState()

    val hasOverlay = remember(a11yConnected, isRunning) { Settings.canDrawOverlays(context) }
    val errorCount = remember(diagLogs) { diagLogs.count { DiagLog.isErrorLine(it) } }
    val canConfigure = !isRunning && !isStarting && !isStopping
    val hasKey = controller.hasAnyActionKey()
    val hasGemini = controller.hasGeminiKey()
    val subtitle = when {
        isStarting -> "Starting live session…"
        isStopping -> "Stopping…"
        isRunning -> label
        else -> "Ready · Tap Talk & speak naturally"
    }
    val buttonTitle = when {
        isStarting -> "Cancel"
        isStopping -> "Stopping…"
        isRunning -> "Stop Session"
        else -> "Start Talking"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A1120), StardiveBackground, Color(0xFF05080D)),
                ),
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 42.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Professional top header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Stardive",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.5).sp,
                            ),
                            color = StardiveTextPrimary,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = StardiveCyan.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, StardiveCyan.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = "PRO",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    fontSize = 9.sp,
                                ),
                                color = StardiveCyan,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = StardiveTextSecondary,
                    )
                }

                // 1-tap Live Logs button with error indicator dot
                Box {
                    IconButton(
                        onClick = onOpenLogs,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(StardiveCard)
                            .border(1.dp, StardiveBorder, CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BugReport,
                            contentDescription = "Live Logs & Diagnostics",
                            tint = if (errorCount > 0) StardiveRed else StardiveCyan,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (errorCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(StardiveRed)
                                .border(1.5.dp, StardiveBackground, CircleShape),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = onOpenSettings,
                    enabled = canConfigure,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(StardiveCard)
                        .border(1.dp, StardiveBorder, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Settings",
                        tint = if (canConfigure) StardiveTextPrimary else Color.Gray,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Readiness status chips row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip("Accessibility", a11yConnected, StardiveGreen, StardiveOrange)
                StatusChip("Overlay", hasOverlay, StardiveGreen, StardiveOrange)
                StatusChip(if (hasGemini) "Gemini Direct" else "API Key", hasKey, StardiveGreen, StardiveRed)
                if (isMirroring) {
                    StatusChip("LIVE $mirrorFrames", true, StardiveGreen, StardiveGreen)
                }
                if (latencyBadge.isNotEmpty()) {
                    StatusChip("⚡ $latencyBadge", true, StardiveCyan, StardiveCyan)
                } else if (turboMode) {
                    StatusChip("⚡ Turbo", true, StardiveCyan, StardiveCyan)
                }
            }

            Spacer(Modifier.height(14.dp))

            // Scrollable workspace
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Hero Voice Orb Card
                HeroVoiceCard(
                    isRunning = isRunning,
                    isStarting = isStarting,
                    label = label,
                    heard = heard,
                    level = if (isRunning) level else 0f,
                )

                if (!a11yConnected || !hasKey) {
                    SetupBanner(
                        needsAccessibility = !a11yConnected,
                        needsKey = !hasKey,
                        onClick = onOpenSettings,
                    )
                }

                activeTask?.let { task ->
                    if (task.planSteps.isNotEmpty() || task.lastVerification.isNotBlank() || canRollback) {
                        val phaseColor = when (task.phase) {
                            com.stardive.android.agent.AgentLoopPhase.COMPLETE -> StardiveGreen
                            com.stardive.android.agent.AgentLoopPhase.REPLAN,
                            com.stardive.android.agent.AgentLoopPhase.REFLECT -> StardiveOrange
                            com.stardive.android.agent.AgentLoopPhase.BLOCKED -> StardiveRed
                            else -> StardiveCyan
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = StardiveCard,
                            border = BorderStroke(1.dp, phaseColor.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "AUTONOMOUS PLAN",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.7.sp),
                                        color = StardiveTextSecondary,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (canRollback) {
                                            Text(
                                                text = "UNDO",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = StardiveOrange,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(StardiveOrange.copy(alpha = 0.16f))
                                                    .clickable { controller.rollbackLastAction() }
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            )
                                        }
                                        Text(
                                            text = task.phase.name,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = phaseColor,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(phaseColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = task.goal,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = StardiveTextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                task.planSteps.take(4).forEach { step ->
                                    Text(
                                        text = (if (step.done) "✓ " else "○ ") + step.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (step.done) StardiveGreen else StardiveTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (task.lastVerification.isNotBlank()) {
                                    Text(
                                        text = task.lastVerification,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StardiveCyan.copy(alpha = 0.85f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                ModelPickersCard(
                    controller = controller,
                    enabled = canConfigure,
                    onOpenActionPicker = onOpenActionPicker,
                )

                // Persistent conversation memory header + recent bubbles
                if (utterances.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Filled.History,
                                contentDescription = null,
                                tint = StardiveIndigo,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "CONVERSATION MEMORY",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.7.sp,
                                ),
                                color = StardiveTextSecondary,
                            )
                        }
                        Text(
                            text = "${memoryEntries.size} saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = StardiveIndigo,
                        )
                    }

                    utterances.takeLast(6).reversed().forEach { text ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = StardiveCard,
                            border = BorderStroke(1.dp, StardiveBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StardiveTextPrimary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            if (problem.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StardiveRed.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, StardiveRed.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                        .clickable { onOpenLogs() },
                ) {
                    Text(
                        text = "$problem  (Tap to view logs)",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFB4C0),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Primary Talk / Stop CTA button
            Button(
                onClick = {
                    if (isRunning || isStarting) controller.stopAsync() else onTalkClicked()
                },
                enabled = !isStopping,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning || isStarting) StardiveRed else StardiveBlue,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(58.dp),
            ) {
                Icon(
                    imageVector = if (isRunning || isStarting) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = buttonTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Developed by Pawan Kumar Bhagaus · v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = StardiveTextSecondary.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun HeroVoiceCard(
    isRunning: Boolean,
    isStarting: Boolean,
    label: String,
    heard: String,
    level: Float,
) {
    val active = isRunning || isStarting
    val infinite = rememberInfiniteTransition(label = "orbPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseScale",
    )
    val orbScale = if (active) pulse + (level * 0.14f) else 1f
    val accent = when {
        isStarting -> StardiveOrange
        isRunning -> StardiveCyan
        else -> StardiveBlue
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StardiveCard,
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.42f) else StardiveBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = if (active) 0.16f else 0.08f), Color.Transparent),
                        radius = 480f,
                    ),
                )
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .scale(orbScale)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(accent.copy(alpha = 0.9f), StardiveIndigo.copy(alpha = 0.85f)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = if (active) label else "Tap Start Talking",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = StardiveTextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    heard.isNotEmpty() -> "“$heard”"
                    active -> "Listening in English & Hinglish…"
                    else -> "Full-screen AI control with live cursor & memory"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (heard.isNotEmpty()) StardiveCyan else StardiveTextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            LevelBar(
                level = level,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            )
        }
    }
}

@Composable
private fun StatusChip(label: String, ok: Boolean, okColor: Color, badColor: Color) {
    val color = if (ok) okColor else badColor
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = color,
            )
        }
    }
}

@Composable
private fun SetupBanner(
    needsAccessibility: Boolean,
    needsKey: Boolean,
    onClick: () -> Unit,
) {
    val msg = when {
        needsAccessibility && needsKey -> "Enable Accessibility Service and add your OpenRouter key in Settings to start."
        needsAccessibility -> "Enable Stardive Accessibility Service in Settings so it can read & tap the screen."
        else -> "Add your OpenRouter API key in Settings to power voice actions."
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StardiveOrange.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, StardiveOrange.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = StardiveOrange,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFDE68A),
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = StardiveOrange,
            )
        }
    }
}

@Composable
fun ModelPickersCard(
    controller: SessionController,
    enabled: Boolean,
    onOpenActionPicker: () -> Unit,
) {
    val actionChoice by controller.actionChoice.collectAsState()
    val voiceChoice by controller.voiceChoice.collectAsState()
    val models by controller.actionCatalog.models.collectAsState()
    val isRunning by controller.isRunning.collectAsState()
    var voiceMenuOpen by remember { mutableStateOf(false) }

    val actionTitle = when (val c = actionChoice) {
        ActionChoice.Automatic -> "Automatic"
        is ActionChoice.Model -> models.firstOrNull { it.id == c.id }?.name
            ?: controller.actionCatalog.model(c.id).name
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = StardiveCard,
            border = BorderStroke(1.dp, StardiveBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable(enabled = enabled, onClick = onOpenActionPicker)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(StardiveBlue.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.TouchApp,
                            contentDescription = null,
                            tint = StardiveBlue,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Actions",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = StardiveTextPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StardiveCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = StardiveTextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                HorizontalDivider(
                    color = StardiveBorder,
                    modifier = Modifier.padding(start = 60.dp),
                )

                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .clickable(enabled = enabled) { voiceMenuOpen = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(StardiveIndigo.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = null,
                                tint = StardiveIndigo,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Voice input",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = StardiveTextPrimary,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = voiceChoice.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StardiveCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = null,
                            tint = StardiveTextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = voiceMenuOpen,
                        onDismissRequest = { voiceMenuOpen = false },
                        containerColor = StardiveCardElevated,
                    ) {
                        listOf(VoiceChoice.Automatic, VoiceChoice.Soniox, VoiceChoice.AndroidSpeech).forEach { choice ->
                            DropdownMenuItem(
                                text = { Text(choice.title) },
                                onClick = {
                                    controller.setVoiceChoice(choice)
                                    voiceMenuOpen = false
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("OpenRouter · Live (alpha)", color = StardiveTextSecondary, style = MaterialTheme.typography.labelSmall) },
                            onClick = {},
                            enabled = false,
                        )
                        OpenRouterSpeechRecognizer.Model.entries.filter { it.isLive }.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.title) },
                                onClick = {
                                    controller.setVoiceChoice(VoiceChoice.OpenRouter(model))
                                    voiceMenuOpen = false
                                },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("OpenRouter · After a pause", color = StardiveTextSecondary, style = MaterialTheme.typography.labelSmall) },
                            onClick = {},
                            enabled = false,
                        )
                        OpenRouterSpeechRecognizer.Model.entries.filter { !it.isLive }.forEach { model ->
                            DropdownMenuItem(
                                text = { Text(model.title) },
                                onClick = {
                                    controller.setVoiceChoice(VoiceChoice.OpenRouter(model))
                                    voiceMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = if (isRunning) "Stop the session to change models." else voiceChoice.hint,
            style = MaterialTheme.typography.bodySmall,
            color = StardiveTextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun LevelBar(level: Float, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 90),
        label = "micLevel",
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0x1EFFFFFF)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated.coerceAtLeast(0.03f))
                .height(6.dp)
                .clip(CircleShape)
                .background(
                    Brush.horizontalGradient(listOf(StardiveBlue, StardiveCyan)),
                ),
        )
    }
}
