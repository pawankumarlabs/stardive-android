package com.stardive.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.stardive.android.accessibility.DiagLog
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveCyan
import com.stardive.android.ui.theme.StardiveRed
import com.stardive.android.ui.theme.StardiveTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentTapsScreen(
    controller: SessionController,
    onBack: () -> Unit,
) {
    val taps by controller.recentTaps.collectAsState()
    val logs by controller.diagLogs.collectAsState()
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = {
                        if (tab == 0) controller.clearTaps() else DiagLog.clear()
                    }) {
                        Text("Clear", color = StardiveRed)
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
                .padding(padding),
        ) {
            TabRow(
                selectedTabIndex = tab,
                containerColor = StardiveBackground,
                contentColor = StardiveCyan,
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Recent taps (${taps.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Live logs (${logs.size})") })
            }

            val itemsList = if (tab == 0) taps else logs
            if (itemsList.isEmpty()) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        if (tab == 0) "No recent taps" else "No diagnostic logs yet",
                        color = StardiveTextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(itemsList) { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StardiveCard,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = entry,
                                color = Color.White,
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
