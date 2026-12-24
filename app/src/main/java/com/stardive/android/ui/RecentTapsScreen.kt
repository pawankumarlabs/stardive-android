package com.stardive.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults.SecondaryIndicator
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.stardive.android.BuildConfig
import com.stardive.android.accessibility.DiagLog
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveBorder
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveCyan
import com.stardive.android.ui.theme.StardiveGreen
import com.stardive.android.ui.theme.StardiveIndigo
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveSurface
import com.stardive.android.ui.theme.StardiveTextPrimary
import com.stardive.android.ui.theme.StardiveTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentTapsScreen(
    controller: SessionController,
    onBack: () -> Unit,
    initialTab: Int = 0,
) {
    val context = LocalContext.current
    val taps by controller.recentTaps.collectAsState()
    val logs by controller.diagLogs.collectAsState()
    var tab by remember { mutableIntStateOf(initialTab) }
    var filter by remember { mutableStateOf("ALL") }
    var query by remember { mutableStateOf("") }

    val errorCount = remember(logs) { logs.count { DiagLog.isErrorLine(it) } }
    val filteredLogs = remember(logs, filter, query) {
        val q = query.trim().lowercase()
        logs.filter { line ->
            val tag = DiagLog.tagOf(line)
            val tagMatch = when (filter) {
                "ALL" -> true
                "ERR" -> DiagLog.isErrorLine(line)
                "SYS" -> tag == "SYS" || tag == "NET" || tag == "MEM" || tag == "UI"
                else -> tag == filter
            }
            val queryMatch = q.isEmpty() || line.lowercase().contains(q)
            tagMatch && queryMatch
        }
    }

    fun copyAll() {
        val report = controller.buildDiagnosticsReport()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Stardive Diagnostics", report))
        Toast.makeText(context, "Full diagnostics copied!", Toast.LENGTH_SHORT).show()
    }

    fun shareLogFile() {
        runCatching {
            val report = controller.buildDiagnosticsReport()
            val file = DiagLog.writeExportFile(context, report)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Stardive Android Logs v${BuildConfig.VERSION_NAME}")
                putExtra(Intent.EXTRA_TEXT, "Stardive diagnostic report attached (${logs.size} logs, $errorCount errors).")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Share Stardive Logs"))
        }.onFailure {
            Toast.makeText(context, "Share failed: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Live Logs & Diagnostics",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Text(
                            "${logs.size} events · $errorCount errors",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (errorCount > 0) StardiveRed else StardiveTextSecondary,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { copyAll() }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy report", tint = StardiveTextPrimary)
                    }
                    IconButton(onClick = { shareLogFile() }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share log file", tint = StardiveCyan)
                    }
                    IconButton(onClick = {
                        if (tab == 0) DiagLog.clear() else controller.clearTaps()
                    }) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Clear", tint = StardiveRed)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = StardiveSurface,
                    titleContentColor = StardiveTextPrimary,
                    navigationIconContentColor = StardiveTextPrimary,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Device & build summary strip
            Surface(
                color = StardiveSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InfoPill("${Build.MANUFACTURER} ${Build.MODEL}", StardiveBlue)
                    InfoPill("Android ${Build.VERSION.RELEASE}", StardiveIndigo)
                    InfoPill("v${BuildConfig.VERSION_NAME}", StardiveGreen)
                }
            }

            TabRow(
                selectedTabIndex = tab,
                containerColor = StardiveSurface,
                contentColor = StardiveCyan,
                indicator = { tabPositions ->
                    SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[tab]),
                        color = StardiveCyan,
                    )
                },
            ) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = {
                        Text(
                            "Live logs (${logs.size})",
                            fontWeight = if (tab == 0) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = {
                        Text(
                            "Recent taps (${taps.size})",
                            fontWeight = if (tab == 1) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                )
            }

            if (tab == 0) {
                // Search bar + filter chips
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StardiveBackground)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Filter logs (error, youtube, voice...)", color = StardiveTextSecondary) },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = StardiveTextSecondary, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search", tint = StardiveTextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = StardiveCyan,
                            unfocusedBorderColor = StardiveBorder,
                            focusedContainerColor = StardiveCard,
                            unfocusedContainerColor = StardiveCard,
                            focusedTextColor = StardiveTextPrimary,
                            unfocusedTextColor = StardiveTextPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val chips = listOf(
                            "ALL" to "All",
                            "ERR" to "Errors ($errorCount)",
                            "VOICE" to "Voice",
                            "AI" to "AI",
                            "ACT" to "Actions",
                            "SYS" to "System",
                        )
                        chips.forEach { (key, label) ->
                            val selected = filter == key
                            val accent = if (key == "ERR") StardiveRed else StardiveCyan
                            FilterChip(
                                selected = selected,
                                onClick = { filter = key },
                                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = accent.copy(alpha = 0.18f),
                                    selectedLabelColor = accent,
                                    containerColor = StardiveCard,
                                    labelColor = StardiveTextSecondary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = StardiveBorder,
                                    selectedBorderColor = accent.copy(alpha = 0.5f),
                                ),
                            )
                        }
                    }
                }

                if (filteredLogs.isEmpty()) {
                    EmptyState(
                        title = if (logs.isEmpty()) "No logs captured yet" else "No matching log lines",
                        subtitle = "Talk to Stardive or run actions — every voice event, AI turn, action, network event, and error appears here automatically.",
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredLogs) { line ->
                            LogRowCard(line = line, context = context)
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            } else {
                if (taps.isEmpty()) {
                    EmptyState(
                        title = "No recent taps",
                        subtitle = "Accessibility taps and gestures performed by Stardive will be logged here.",
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(taps) { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = StardiveCard,
                                border = BorderStroke(1.dp, StardiveBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = entry,
                                    color = StardiveTextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun LogRowCard(line: String, context: Context) {
    val tag = remember(line) { DiagLog.tagOf(line) }
    val tagColor = when (tag) {
        "ERR", "ERROR", "CRASH" -> StardiveRed
        "VOICE" -> StardiveCyan
        "AI" -> StardiveIndigo
        "ACT", "TAP" -> StardiveGreen
        "NET", "MEM" -> StardiveOrange
        else -> StardiveBlue
    }
    val timeEnd = line.indexOf(' ').takeIf { it > 0 } ?: 0
    val stamp = if (timeEnd > 0) line.substring(0, timeEnd) else ""
    val body = line.substringAfter("] ", missingDelimiterValue = line)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (tag == "ERR" || tag == "CRASH") StardiveRed.copy(alpha = 0.08f) else StardiveCard,
        border = BorderStroke(1.dp, if (tag == "ERR" || tag == "CRASH") StardiveRed.copy(alpha = 0.35f) else StardiveBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Log line", line))
                Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
            },
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(tagColor.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = tag,
                        color = tagColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (stamp.isNotEmpty()) {
                    Text(
                        text = stamp,
                        color = StardiveTextSecondary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = body,
                color = StardiveTextPrimary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = StardiveTextPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = StardiveTextSecondary,
        )
    }
}
