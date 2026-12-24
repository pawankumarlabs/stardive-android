package com.stardive.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.stardive.android.data.ProviderEndpoint
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveTextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderPickerScreen(
    controller: SessionController,
    onBack: () -> Unit,
) {
    val catalog = controller.actionCatalog
    val choice by controller.actionChoice.collectAsState()
    val routing by catalog.routing.collectAsState()
    val selectedTag = catalog.providerFor(choice)
    val scope = rememberCoroutineScope()

    var endpoints by remember { mutableStateOf<List<ProviderEndpoint>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }

    fun load() {
        loading = true
        scope.launch {
            endpoints = runCatching { ProviderEndpoint.fetch(choice.primaryId) }.getOrDefault(emptyList())
            loading = false
        }
    }

    LaunchedEffect(choice.primaryId) { load() }

    val filtered = endpoints.filter {
        query.isBlank() || "${it.name} ${it.id} ${it.tier}".contains(query.trim(), ignoreCase = true)
    }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = { Text("Provider") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search providers or tiers") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }

            item {
                Surface(shape = RoundedCornerShape(14.dp), color = StardiveCard) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                catalog.setProvider(null, choice)
                                onBack()
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Use routing preference", color = Color.White, fontWeight = FontWeight.Medium)
                            Text(routing.title, color = StardiveTextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (selectedTag == null) {
                            Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveBlue)
                        }
                    }
                }
            }

            if (loading) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Loading providers…", color = StardiveTextSecondary)
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    TextButton(onClick = { load() }) {
                        Text("Providers unavailable. Retry")
                    }
                }
            } else {
                items(filtered, key = { it.id }) { ep ->
                    Surface(shape = RoundedCornerShape(14.dp), color = StardiveCard) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    catalog.setProvider(ep.id, choice)
                                    onBack()
                                }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(ep.name, color = Color.White, fontWeight = FontWeight.Medium)
                                    if (ep.tier != "default") {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            ep.tier.replaceFirstChar { it.uppercase() },
                                            color = StardiveOrange,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                }
                                Text(
                                    "${ep.id}  ·  ${ep.rates}",
                                    color = StardiveTextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (ep.id == selectedTag) {
                                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveBlue)
                            }
                        }
                    }
                }
            }
        }
    }
}
