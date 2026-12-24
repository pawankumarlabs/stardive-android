package com.stardive.android.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.stardive.android.actionmodels.ActionPreset
import com.stardive.android.actionmodels.OpenRouterRouting
import com.stardive.android.data.ActionChoice
import com.stardive.android.data.CatalogModel
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveTextSecondary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionModelPickerScreen(
    controller: SessionController,
    onBack: () -> Unit,
    onOpenProviderPicker: () -> Unit,
) {
    val catalog = controller.actionCatalog
    val actionChoice by controller.actionChoice.collectAsState()
    val routing by catalog.routing.collectAsState()
    val models by catalog.models.collectAsState()
    val favorites by catalog.favorites.collectAsState()
    val loading by catalog.loading.collectAsState()
    val failed by catalog.failed.collectAsState()
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var routingMenuOpen by remember { mutableStateOf(false) }
    var effortMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        catalog.refresh()
    }

    val currentModel = catalog.model(actionChoice.primaryId)
    val currentProvider = catalog.providerFor(actionChoice)
    val currentEffort = catalog.effortFor(actionChoice)

    val recommended = ActionPreset.entries.map { preset ->
        models.firstOrNull { it.id == preset.modelId } ?: CatalogModel.placeholder(preset.modelId)
    }.filter { it.matches(query) }

    val favModels = favorites.map { id ->
        models.firstOrNull { it.id == id } ?: CatalogModel.placeholder(id)
    }.filter { it.matches(query) }

    val allFiltered = models.filter { it.matches(query) }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = { Text("Actions Model") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { catalog.refresh() } }, enabled = !loading) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh catalog", tint = Color.White)
                        }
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
                    placeholder = { Text("Search model or provider") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }

            // Routing / Provider / Reasoning quick options
            item {
                Surface(shape = RoundedCornerShape(14.dp), color = StardiveCard) {
                    Column {
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { routingMenuOpen = true }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Routing", color = Color.White, modifier = Modifier.weight(1f))
                                Text(routing.title, color = StardiveBlue)
                                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = StardiveTextSecondary)
                            }
                            DropdownMenu(expanded = routingMenuOpen, onDismissRequest = { routingMenuOpen = false }) {
                                OpenRouterRouting.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.title) },
                                        onClick = {
                                            catalog.setRouting(option)
                                            routingMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenProviderPicker)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Provider", color = Color.White, modifier = Modifier.weight(1f))
                            Text(currentProvider ?: routing.title, color = StardiveBlue)
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = StardiveTextSecondary)
                        }
                        if (currentModel.efforts.isNotEmpty()) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { effortMenuOpen = true }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Reasoning", color = Color.White, modifier = Modifier.weight(1f))
                                    Text(currentEffort?.replaceFirstChar { it.uppercase() } ?: "Default", color = StardiveBlue)
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = StardiveTextSecondary)
                                }
                                DropdownMenu(expanded = effortMenuOpen, onDismissRequest = { effortMenuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Model default") },
                                        onClick = {
                                            catalog.setEffort(null, actionChoice)
                                            effortMenuOpen = false
                                        },
                                    )
                                    currentModel.efforts.forEach { level ->
                                        DropdownMenuItem(
                                            text = { Text(level.replaceFirstChar { it.uppercase() }) },
                                            onClick = {
                                                catalog.setEffort(level, actionChoice)
                                                effortMenuOpen = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Automatic choice
            if (query.isBlank() || "automatic".contains(query.trim(), ignoreCase = true)) {
                item {
                    SectionLabel("Default")
                    Surface(shape = RoundedCornerShape(14.dp), color = StardiveCard) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.setActionChoice(ActionChoice.Automatic)
                                    onBack()
                                }
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Automatic", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "DeepSeek V4.1 Flash, falls back to GPT-6.1 Terra",
                                    color = StardiveTextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (actionChoice == ActionChoice.Automatic) {
                                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveBlue)
                            }
                        }
                    }
                }
            }

            if (favModels.isNotEmpty()) {
                item { SectionLabel("Favorites") }
                items(favModels, key = { "fav_${it.id}" }) { model ->
                    ModelRow(
                        model = model,
                        selected = actionChoice == ActionChoice.Model(model.id),
                        favorite = true,
                        onSelect = {
                            controller.setActionChoice(ActionChoice.Model(model.id))
                            onBack()
                        },
                        onToggleFavorite = { catalog.toggleFavorite(model.id) },
                    )
                }
            }

            if (recommended.isNotEmpty()) {
                item { SectionLabel("Recommended") }
                items(recommended, key = { "rec_${it.id}" }) { model ->
                    ModelRow(
                        model = model,
                        selected = actionChoice == ActionChoice.Model(model.id),
                        favorite = model.id in favorites,
                        onSelect = {
                            controller.setActionChoice(ActionChoice.Model(model.id))
                            onBack()
                        },
                        onToggleFavorite = { catalog.toggleFavorite(model.id) },
                    )
                }
            }

            if (allFiltered.isNotEmpty()) {
                item { SectionLabel("All Vision Models (${allFiltered.size})") }
                items(allFiltered, key = { "all_${it.id}" }) { model ->
                    ModelRow(
                        model = model,
                        selected = actionChoice == ActionChoice.Model(model.id),
                        favorite = model.id in favorites,
                        onSelect = {
                            controller.setActionChoice(ActionChoice.Model(model.id))
                            onBack()
                        },
                        onToggleFavorite = { catalog.toggleFavorite(model.id) },
                    )
                }
            } else if (failed) {
                item {
                    Text(
                        "Couldn't refresh OpenRouter model catalog. Using built-in presets.",
                        color = StardiveTextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = StardiveTextSecondary,
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ModelRow(
    model: CatalogModel,
    selected: Boolean,
    favorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = StardiveCard) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = "Favorite",
                    tint = if (favorite) StardiveOrange else StardiveTextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(model.name, color = Color.White, fontWeight = FontWeight.Medium)
                Text(
                    "${model.provider}  ·  ${model.inputPrice} in / ${model.outputPrice} out",
                    color = StardiveTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveBlue)
            }
        }
    }
}
