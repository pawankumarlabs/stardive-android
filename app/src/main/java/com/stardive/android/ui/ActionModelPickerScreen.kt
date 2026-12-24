package com.stardive.android.ui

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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stardive.android.actionmodels.ActionPreset
import com.stardive.android.actionmodels.OpenRouterRouting
import com.stardive.android.data.ActionChoice
import com.stardive.android.data.CatalogModel
import com.stardive.android.data.SessionController
import com.stardive.android.ui.theme.StardiveBackground
import com.stardive.android.ui.theme.StardiveBlue
import com.stardive.android.ui.theme.StardiveBorder
import com.stardive.android.ui.theme.StardiveCard
import com.stardive.android.ui.theme.StardiveCyan
import com.stardive.android.ui.theme.StardiveGreen
import com.stardive.android.ui.theme.StardiveOrange
import com.stardive.android.ui.theme.StardiveSurface
import com.stardive.android.ui.theme.StardiveTextPrimary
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
    var planFilter by remember { mutableStateOf("ALL") } // ALL, FREE, PAID, FAV
    var routingMenuOpen by remember { mutableStateOf(false) }
    var effortMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        catalog.refresh()
    }

    val currentModel = catalog.model(actionChoice.primaryId)
    val currentProvider = catalog.providerFor(actionChoice)
    val currentEffort = catalog.effortFor(actionChoice)

    val allMatched = remember(models, query) { models.filter { it.matches(query) } }
    val freeModels = remember(allMatched) { allMatched.filter { it.isFree } }
    val paidModels = remember(allMatched) { allMatched.filter { !it.isFree } }

    val recommended = remember(models, query) {
        ActionPreset.entries.map { preset ->
            models.firstOrNull { it.id == preset.modelId } ?: CatalogModel.placeholder(preset.modelId)
        }.filter { it.matches(query) }
    }

    val favModels = remember(models, favorites, query) {
        favorites.map { id ->
            models.firstOrNull { it.id == id } ?: CatalogModel.placeholder(id)
        }.filter { it.matches(query) }
    }

    Scaffold(
        containerColor = StardiveBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Actions Model", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${freeModels.size} Free · ${paidModels.size} Paid vision models",
                            style = MaterialTheme.typography.labelSmall,
                            color = StardiveTextSecondary,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { catalog.refresh() } }, enabled = !loading) {
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = StardiveCyan)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh catalog", tint = StardiveTextPrimary)
                        }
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search model, provider, or 'free'", color = StardiveTextSecondary) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = StardiveTextSecondary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StardiveCyan,
                        unfocusedBorderColor = StardiveBorder,
                        focusedContainerColor = StardiveCard,
                        unfocusedContainerColor = StardiveCard,
                        focusedTextColor = StardiveTextPrimary,
                        unfocusedTextColor = StardiveTextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
            }

            // Plan filter chips: All / FREE / Paid / Favorites
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val chips = listOf(
                        Triple("ALL", "All (${allMatched.size})", StardiveCyan),
                        Triple("FREE", "FREE (${freeModels.size})", StardiveGreen),
                        Triple("PAID", "Paid (${paidModels.size})", StardiveBlue),
                        Triple("FAV", "Favorites (${favModels.size})", StardiveOrange),
                    )
                    chips.forEach { (key, label, accent) ->
                        val selected = planFilter == key
                        FilterChip(
                            selected = selected,
                            onClick = { planFilter = key },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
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

            // Routing / Provider / Reasoning quick options
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StardiveCard,
                    border = BorderStroke(1.dp, StardiveBorder),
                ) {
                    Column {
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { routingMenuOpen = true }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Routing", color = StardiveTextPrimary, modifier = Modifier.weight(1f))
                                Text(routing.title, color = StardiveCyan)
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
                            Text("Provider", color = StardiveTextPrimary, modifier = Modifier.weight(1f))
                            Text(currentProvider ?: routing.title, color = StardiveCyan)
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
                                    Text("Reasoning", color = StardiveTextPrimary, modifier = Modifier.weight(1f))
                                    Text(currentEffort?.replaceFirstChar { it.uppercase() } ?: "Default", color = StardiveCyan)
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
            if (planFilter == "ALL" && (query.isBlank() || "automatic".contains(query.trim(), ignoreCase = true))) {
                item {
                    SectionLabel("Default (Auto-Fallback)", StardiveCyan)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = StardiveCard,
                        border = BorderStroke(1.dp, if (actionChoice == ActionChoice.Automatic) StardiveCyan.copy(alpha = 0.5f) else StardiveBorder),
                    ) {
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
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Automatic", color = StardiveTextPrimary, fontWeight = FontWeight.SemiBold)
                                    PlanBadge(isFree = false, customText = "AUTO")
                                }
                                Text(
                                    "DeepSeek V4.1 Flash, falls back to GPT-6.1 Terra",
                                    color = StardiveTextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (actionChoice == ActionChoice.Automatic) {
                                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveCyan)
                            }
                        }
                    }
                }
            }

            // Favorites section
            if ((planFilter == "ALL" || planFilter == "FAV") && favModels.isNotEmpty()) {
                item { SectionLabel("Favorites (${favModels.size})", StardiveOrange) }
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

            // FREE Models section (separate & highlighted!)
            if (planFilter == "ALL" || planFilter == "FREE") {
                if (freeModels.isNotEmpty()) {
                    item { SectionLabel("Free Vision Models · \$0 (${freeModels.size})", StardiveGreen) }
                    items(freeModels, key = { "free_${it.id}" }) { model ->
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
                } else if (planFilter == "FREE") {
                    item {
                        Text(
                            if (loading) "Loading free models from OpenRouter…" else "No free vision models found in the current catalog. Tap Refresh to update.",
                            color = StardiveTextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            // Recommended Paid Presets
            if (planFilter == "ALL" && recommended.isNotEmpty()) {
                item { SectionLabel("Recommended Presets", StardiveBlue) }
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

            // Paid / Pro Models section (separate!)
            if (planFilter == "ALL" || planFilter == "PAID") {
                if (paidModels.isNotEmpty()) {
                    item { SectionLabel("Paid / Pro Vision Models (${paidModels.size})", StardiveBlue) }
                    items(paidModels, key = { "paid_${it.id}" }) { model ->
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
            }

            if (failed && models.isEmpty()) {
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
private fun SectionLabel(text: String, accent: Color = StardiveTextSecondary) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
        color = accent,
        modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun PlanBadge(isFree: Boolean, customText: String? = null) {
    val color = when {
        customText == "AUTO" -> StardiveCyan
        isFree -> StardiveGreen
        else -> StardiveBlue
    }
    val label = customText ?: if (isFree) "FREE" else "PAID"
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
    }
}

@Composable
private fun ModelRow(
    model: CatalogModel,
    selected: Boolean,
    favorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val borderColor = when {
        selected -> StardiveCyan.copy(alpha = 0.55f)
        model.isFree -> StardiveGreen.copy(alpha = 0.28f)
        else -> StardiveBorder
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StardiveCard,
        border = BorderStroke(1.dp, borderColor),
    ) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        model.name,
                        color = StardiveTextPrimary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    PlanBadge(isFree = model.isFree)
                }
                Text(
                    if (model.isFree) {
                        "${model.provider}  ·  Free (\$0 / 1M tokens)"
                    } else {
                        "${model.provider}  ·  ${model.inputPrice} in / ${model.outputPrice} out"
                    },
                    color = if (model.isFree) StardiveGreen.copy(alpha = 0.85f) else StardiveTextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selected) {
                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = StardiveCyan)
            }
        }
    }
}
