package org.battlo.freegrilly.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.food.FoodTemperatures
import org.battlo.freegrilly.data.food.LibraryFood
import org.battlo.freegrilly.data.food.filterLibraryFoods
import org.battlo.freegrilly.data.food.foodLanguage
import org.battlo.freegrilly.data.food.foodTemperatures
import org.battlo.freegrilly.data.food.libraryFoods
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.IconBadge
import org.battlo.freegrilly.ui.theme.GrillyDimens

@Composable
fun MeatLibraryScreen(
    targetProbeId: Int? = null,
    onBack: () -> Unit,
    viewModel: MeatLibraryViewModel = hiltViewModel(),
) {
    val language = foodLanguage(LocalConfiguration.current.locales[0])
    val sources by viewModel.foods.collectAsStateWithLifecycle()
    val foods = remember(sources, language) {
        sources?.let { libraryFoods(it.bundled, it.custom, it.favoriteIds, language) }
    }
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    val assigning by viewModel.assigning.collectAsStateWithLifecycle()
    var search by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedFoodKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editUnit by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<LibraryFood?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val categories = mapOf(
        "beef" to stringResource(R.string.food_category_beef),
        "pork" to stringResource(R.string.food_category_pork),
        "poultry" to stringResource(R.string.food_category_poultry),
        "fish" to stringResource(R.string.food_category_fish),
        "lamb" to stringResource(R.string.food_category_lamb),
        "game" to stringResource(R.string.food_category_game),
        "custom" to stringResource(R.string.food_category_custom),
    )

    Column(Modifier.fillMaxSize()) {
        CompactHeader(
            stringResource(R.string.nav_library),
            onBack = if (targetProbeId != null) onBack else null,
            actions = {
                TextButton(
                    onClick = {
                        editingKey = null
                        editUnit = unit
                        editing = true
                    },
                    enabled = unit != null,
                ) {
                    ButtonIcon(R.drawable.ic_plus)
                    Text(stringResource(R.string.food_add))
                }
            },
        )
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    modifier = Modifier.size(GrillyDimens.iconMd),
                )
            },
            trailingIcon = if (search.isNotEmpty()) {
                {
                    IconButton(onClick = { search = "" }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_x),
                            contentDescription = stringResource(R.string.cancel),
                            modifier = Modifier.size(GrillyDimens.iconMd),
                        )
                    }
                }
            } else null,
            label = { Text(stringResource(R.string.search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )

        val library = foods
        val displayUnit = unit
        if (library == null || displayUnit == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loadFailed) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.error_load_foods))
                        TextButton(onClick = { viewModel.loadFoods() }) { Text(stringResource(R.string.food_retry)) }
                    }
                } else {
                    CircularProgressIndicator()
                }
            }
        } else {
            val filtered = remember(library, selectedCategory, search, categories) {
                filterLibraryFoods(library, search, selectedCategory, categories)
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text(stringResource(R.string.all)) },
                        leadingIcon = {
                            Icon(
                                painterResource(R.drawable.ic_tools_kitchen_2),
                                contentDescription = null,
                                modifier = Modifier.size(GrillyDimens.iconSm),
                            )
                        },
                    )
                }
                items(categories.keys.toList()) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = { Text(categories.getValue(category)) },
                        leadingIcon = {
                            Icon(
                                painterResource(if (category == "custom") R.drawable.ic_star else foodCategoryIcon(category)),
                                contentDescription = null,
                                modifier = Modifier.size(GrillyDimens.iconSm),
                            )
                        },
                    )
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (filtered.isEmpty()) {
                    item { Text(stringResource(R.string.food_no_results)) }
                }
                items(filtered, key = { it.key }) { food ->
                    FoodItemCard(
                        food = food,
                        category = categories[food.category].orEmpty(),
                        unit = displayUnit,
                        canAssign = targetProbeId != null,
                        isExpanded = expandedFoodKey == food.key,
                        assigning = assigning,
                        onToggle = { expandedFoodKey = if (expandedFoodKey == food.key) null else food.key },
                        onFavorite = { viewModel.setFavorite(food) },
                        onEdit = {
                            editingKey = food.key
                            editUnit = displayUnit
                            editing = true
                        },
                        onDelete = { deleting = food },
                        onAssign = { targetC ->
                            if (targetProbeId != null) {
                                viewModel.assignToProbe(targetProbeId, food.name, targetC, onBack)
                            }
                        },
                    )
                }
            }
        }
    }

    val editingFood = foods?.firstOrNull { it.key == editingKey }
    val inputUnit = editUnit
    if (editing && inputUnit != null && (editingKey == null || editingFood != null)) {
        FoodEditor(editingFood, inputUnit, busy, onDismiss = { editing = false }) { name, temperatures ->
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        if (viewModel.saveFood(editingFood?.custom, name, language, temperatures)) {
                            if (editingFood == null) {
                                selectedCategory = "custom"
                                search = ""
                            }
                            editing = false
                        }
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    deleting?.let { food ->
        AlertDialog(
            onDismissRequest = { if (!busy) deleting = null },
            title = { Text(stringResource(R.string.food_delete)) },
            text = { Text(stringResource(R.string.food_delete_confirm, food.name)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (viewModel.deleteFood(food.id)) deleting = null
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.delete_item)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun FoodItemCard(
    food: LibraryFood,
    category: String,
    unit: String,
    canAssign: Boolean,
    isExpanded: Boolean,
    assigning: Boolean,
    onToggle: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAssign: (Float) -> Unit,
) {
    Card(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBadge(foodIcon(food.id, food.category))
                Column(Modifier.weight(1f)) {
                    Text(food.name, style = MaterialTheme.typography.titleMedium)
                    Text(category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onFavorite, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(
                        painterResource(if (food.favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart),
                        contentDescription = stringResource(if (food.favorite) R.string.food_unfavorite else R.string.food_favorite),
                        modifier = Modifier.size(GrillyDimens.iconMd),
                        tint = if (food.favorite) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
            }
            if (isExpanded) {
                food.recommendation?.let {
                    Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
                food.levels.forEach { level ->
                    val (targetC, minC) = level.temperatures
                    val target = TempUtils.formatInput(targetC, unit)
                    val symbol = TempUtils.unitSymbol(unit)
                    val temperatures = minC?.let { minimum ->
                        stringResource(R.string.meat_library_temperature_with_minimum, target, symbol, TempUtils.formatInput(minimum, unit))
                    } ?: stringResource(R.string.meat_library_temperature, target, symbol)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            level.name?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            Text(temperatures, style = MaterialTheme.typography.bodySmall)
                        }
                        if (canAssign) {
                            TextButton(onClick = { onAssign(targetC) }, enabled = !assigning) {
                                ButtonIcon(R.drawable.ic_check)
                                Text(stringResource(R.string.assign))
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp)
                }
                if (food.custom != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = onEdit, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_pencil),
                                contentDescription = stringResource(R.string.food_edit),
                                modifier = Modifier.size(GrillyDimens.iconMd),
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                            Icon(
                                painterResource(R.drawable.ic_trash),
                                contentDescription = stringResource(R.string.food_delete),
                                modifier = Modifier.size(GrillyDimens.iconMd),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoodEditor(
    food: LibraryFood?,
    unit: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, FoodTemperatures) -> Unit,
) {
    var name by rememberSaveable(food?.key) { mutableStateOf(food?.name.orEmpty()) }
    var target by rememberSaveable(food?.key, unit) {
        mutableStateOf(food?.custom?.targetC?.let { TempUtils.formatInput(it, unit) }.orEmpty())
    }
    var minimum by rememberSaveable(food?.key, unit) {
        mutableStateOf(food?.custom?.minC?.let { TempUtils.formatInput(it, unit) }.orEmpty())
    }
    val original = food?.levels?.singleOrNull()?.temperatures
    val temperatures = foodTemperatures(target, minimum, unit, original)
    val symbol = TempUtils.unitSymbol(unit)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(if (food == null) R.string.food_add else R.string.food_edit)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    name, { name = it }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.food_name)) },
                )
                OutlinedTextField(
                    target, { target = it }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.target_temperature_label, symbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    minimum, { minimum = it }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.food_optional_minimum, symbol)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if ((target.isNotBlank() || minimum.isNotBlank()) && temperatures == null) {
                    Text(stringResource(R.string.food_invalid_temperatures), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && name.isNotBlank() && temperatures != null,
                onClick = { temperatures?.let { onSave(name.trim(), it) } },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
        },
    )
}
