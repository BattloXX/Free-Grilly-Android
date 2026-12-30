package org.battlo.freegrilly

import org.battlo.freegrilly.data.food.DonenessLevel
import org.battlo.freegrilly.data.food.FoodEntity
import org.battlo.freegrilly.data.food.FoodItem
import org.battlo.freegrilly.data.food.FoodTemperatures
import org.battlo.freegrilly.data.food.filterLibraryFoods
import org.battlo.freegrilly.data.food.foodLanguage
import org.battlo.freegrilly.data.food.foodTemperatures
import org.battlo.freegrilly.data.food.libraryFoods
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class FoodLibraryTest {
    private val salmon = FoodItem(
        "salmon", "Lachs", "Salmon", "fish",
        recommendation = "Miss im Filet.",
        recommendationEn = "Measure in the fillet.",
        doneness = listOf(DonenessLevel("Fertig", "Done", 63)),
    )

    @Test
    fun `food names doneness and recommendations follow the app language`() {
        val german = libraryFoods(listOf(salmon), emptyList(), emptySet(), foodLanguage(Locale.forLanguageTag("de-AT"))).single()
        val english = libraryFoods(listOf(salmon), emptyList(), emptySet(), foodLanguage(Locale.UK)).single()

        assertEquals("Lachs", german.name)
        assertEquals("Fertig", german.levels.single().name)
        assertEquals("Miss im Filet.", german.recommendation)
        assertEquals("Salmon", english.name)
        assertEquals("Done", english.levels.single().name)
        assertEquals("Measure in the fillet.", english.recommendation)
        assertEquals("de", foodLanguage(Locale.ITALIAN))
    }

    @Test
    fun `favorites of both kinds lead the localized alphabetical list`() {
        val bundled = listOf(salmon, FoodItem("apple", "Apfel", "Apple", "custom"))
        val custom = listOf(
            FoodEntity("custom-1", "Zander", "Pike-perch", "fish", targetC = 63f, isFavorite = true),
            FoodEntity("custom-2", "Forelle", "Trout", "fish", targetC = 63f),
        )
        val foods = libraryFoods(bundled, custom, setOf("salmon"), "en")
        assertEquals(listOf("Pike-perch", "Salmon", "Apple", "Trout"), foods.map { it.name })
        assertEquals(listOf("Salmon"), filterLibraryFoods(foods, "fish", "fish", mapOf("fish" to "Fish")).map { it.name })
        assertTrue(filterLibraryFoods(foods, "salmon", "beef", emptyMap()).isEmpty())
    }

    @Test
    fun `custom food input is stored as Celsius with decimal precision`() {
        val fahrenheit = requireNotNull(foodTemperatures("149,9", "122", "fahrenheit"))
        assertEquals(65.5f, fahrenheit.targetC, 0.0001f)
        assertEquals(50f, requireNotNull(fahrenheit.minC), 0.0001f)
        val celsius = requireNotNull(foodTemperatures("65,5", "", "celcius"))
        assertEquals(65.5f, celsius.targetC, 0.0001f)
        assertNull(celsius.minC)
        assertNull(foodTemperatures("65", "66", "celcius"))
        assertNull(foodTemperatures("65", "NaN", "celcius"))
        assertNull(foodTemperatures("Infinity", "", "fahrenheit"))
    }
    @Test
    fun `editing the name preserves the original temperatures across display units`() {
        val original = FoodTemperatures(65.1f, 60.2f)
        assertEquals(original, foodTemperatures("149.2", "140.4", "fahrenheit", original))
    }

}
