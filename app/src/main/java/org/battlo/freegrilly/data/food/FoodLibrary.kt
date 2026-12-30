package org.battlo.freegrilly.data.food

import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.TempUtils
import java.text.Collator
import java.util.Locale

data class FoodTemperatures(val targetC: Float, val minC: Float?)

internal fun foodTemperatures(
    target: String,
    minimum: String,
    unit: String,
    original: FoodTemperatures? = null,
): FoodTemperatures? {
    fun parse(input: String, previousC: Float?): Float? {
        val normalized = input.trim().replace(',', '.')
        val celsius = if (previousC != null && normalized == TempUtils.formatInput(previousC, unit)) {
            previousC
        } else {
            TempUtils.toCelsius(normalized.toFloatOrNull() ?: return null, unit)
        }
        val shown = TempUtils.displayTemp(celsius, unit)
        return celsius.takeIf { it.isFinite() && it > 0f && shown <= ProbeAlarm.inputBounds(unit).last }
    }

    val targetC = parse(target, original?.targetC) ?: return null
    val minC = if (minimum.isBlank()) null else parse(minimum, original?.minC) ?: return null
    if (minC != null && minC >= targetC) return null
    return FoodTemperatures(targetC, minC)
}

internal fun foodLanguage(locale: Locale): String = if (locale.language == "en") "en" else "de"

internal fun foodTranslation(de: String, en: String, language: String): String =
    if (language == "en") en.ifBlank { de } else de.ifBlank { en }

internal data class LibraryFood(
    val id: String,
    val name: String,
    val category: String,
    val icon: String,
    val favorite: Boolean,
    val levels: List<LibraryDoneness>,
    val recommendation: String? = null,
    val custom: FoodEntity? = null,
) {
    val key: String get() = if (custom == null) "bundled:$id" else "custom:$id"
}

internal data class LibraryDoneness(val name: String?, val temperatures: FoodTemperatures)

internal fun libraryFoods(
    bundled: List<FoodItem>,
    custom: List<FoodEntity>,
    favoriteIds: Set<String>,
    language: String,
): List<LibraryFood> {
    val items = bundled.map { food ->
        LibraryFood(
            food.id, foodTranslation(food.nameDe, food.nameEn, language), food.category,
            food.icon, food.id in favoriteIds,
            food.doneness.map { level ->
                LibraryDoneness(
                    foodTranslation(level.levelDe, level.levelEn, language),
                    FoodTemperatures(level.targetC.toFloat(), level.minC?.toFloat()),
                )
            },
            foodTranslation(food.recommendation.orEmpty(), food.recommendationEn.orEmpty(), language)
                .ifBlank { null },
        )
    } + custom.map { food ->
        LibraryFood(
            food.id, foodTranslation(food.nameDe, food.nameEn, language), "custom", food.icon,
            food.isFavorite, listOf(LibraryDoneness(null, FoodTemperatures(food.targetC, food.minC))),
            custom = food,
        )
    }
    val collator = Collator.getInstance(Locale.forLanguageTag(language))
    return items.sortedWith(compareByDescending<LibraryFood> { it.favorite }
        .thenBy(collator, LibraryFood::name)
        .thenBy(LibraryFood::key))
}

internal fun filterLibraryFoods(
    foods: List<LibraryFood>,
    query: String,
    category: String?,
    categoryNames: Map<String, String>,
): List<LibraryFood> {
    val term = query.trim()
    return foods.filter { food ->
        (category == null || food.category == category) &&
            (food.name.contains(term, ignoreCase = true) ||
                categoryNames[food.category].orEmpty().contains(term, ignoreCase = true))
    }
}
