package com.stardive.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.GraphicEq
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stardive.android.data.ActionChoice
import com.stardive.android.data.SessionController
import com.stardive.android.data.VoiceChoice
import com.stardive.android.speech.OpenRouterSpeechRecognizer
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveCyan
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveTextSecondary

@Composable
fun MainScreen(
    controller: SessionController,
    onOpenSettings: () -> Unit,
    onOpenActionPicker: () -> Unit,
    onTalkClicked: () -> Unit,
) {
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

    val canConfigure = !isRunning && !isStarting && !isStopping
    val hasKey = controller.hasOpenRouterKey()
    val subtitle = if (isRunning || isStarting) label else "Tap Talk, allow Screen Mirror, then speak."
    val buttonTitle = when {
        isStarting -> "Cancel"
        isStopping -> "Stopping…"
        isRunning -> "Stop"
        else -> "Talk"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StardiveBackground)
            .padding(top = 32.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Header with centered title and Settings gear
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Stardive",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StardiveTextSecondary,
                    textAlign = TextAlign.Center,
                )
                if (isMirroring || latencyBadge.isNotEmpty() || turboMode) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isMirroring) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF22C55E).copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = "● LIVE MIRROR (${mirrorFrames})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF4ADE80),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                        if (latencyBadge.isNotEmpty() || turboMode) {
                            Surface(
                                shape = CircleShape,
                                color = StardiveCyan.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    text = if (latencyBadge.isNotEmpty()) "⚡ $latencyBadge" else "⚡ Turbo Mode",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = StardiveCyan,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
            IconButton(
                onClick = onOpenSettings,
                enabled = canConfigure,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(StardiveCard),
            ) {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = if (canConfigure) Color.White else Color.Gray,
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        // Live audio level bar
        LevelBar(
            level = if (isRunning) level else 0f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 44.dp)
                .height(6.dp),
        )

        Spacer(Modifier.height(20.dp))

        // Scrollable content: setup notice, model pickers, transcripts
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!a11yConnected || !hasKey) {
                SetupBanner(
                    needsAccessibility = !a11yConnected,
                    needsKey = !hasKey,
                    onClick = onOpenSettings,
                )
            }

            ModelPickersCard(
                controller = controller,
                enabled = canConfigure,
                onOpenActionPicker = onOpenActionPicker,
            )

            utterances.forEach { text ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StardiveCard,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            if (isRunning && heard.isNotEmpty() && heard != utterances.lastOrNull()) {
                Text(
                    text = heard,
                    style = MaterialTheme.typography.bodyLarge,
                    color = StardiveTextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        if (problem.isNotEmpty()) {
            Text(
                text = problem,
                style = MaterialTheme.typography.bodySmall,
                color = StardiveRed,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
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
                .padding(horizontal = 24.dp)
                .height(60.dp),
        ) {
            Icon(
                imageVector = if (isRunning || isStarting) Icons.Filled.Stop else Icons.Filled.GraphicEq,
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
            text = "Developed by Pawan Kumar Bhagaus",
            style = MaterialTheme.typography.labelSmall,
            color = StardiveTextSecondary.copy(alpha = 0.72f),
            textAlign = TextAlign.Center,
        )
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
        color = StardiveOrange.copy(alpha = 0.14f),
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
                color = Color(0xFFFFE4C4),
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = StardiveCard,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                // Actions row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(enabled = enabled, onClick = onOpenActionPicker)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.TouchApp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Actions",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = actionTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = StardiveBlue,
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
                    color = Color(0x1FFFFFFF),
                    modifier = Modifier.padding(start = 48.dp),
                )

                // Voice input row
                Box {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable(enabled = enabled) { voiceMenuOpen = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Voice input",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = voiceChoice.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = StardiveBlue,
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
            .background(Color(0x1FFFFFFF)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated.coerceAtLeast(0.02f))
                .height(6.dp)
                .clip(CircleShape)
                .background(StardiveCyan),
        )
    }
}
