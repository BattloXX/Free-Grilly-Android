package org.battlo.freegrilly

import kotlinx.serialization.json.Json
import org.battlo.freegrilly.data.food.FoodItem
import org.battlo.freegrilly.ui.library.foodCategoryIcon
import org.battlo.freegrilly.ui.library.foodIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FoodIconsTest {
    private val foods = Json { ignoreUnknownKeys = true }
        .decodeFromString<List<FoodItem>>(File("src/main/assets/foods.json").readText())

    @Test
    fun everyBundledFoodHasItsOwnIcon() {
        assertTrue(foods.isNotEmpty())
        foods.forEach { assertNotEquals(it.id, R.drawable.ic_tools_kitchen_2, foodIcon(it.id, it.category)) }
    }

    @Test
    fun recognisableCutsDifferFromTheirCategory() {
        assertEquals(R.drawable.ic_burger, foodIcon("turkey_burger", "poultry"))
        assertEquals(R.drawable.ic_sausage, foodIcon("pork_brats", "pork"))
        assertEquals(R.drawable.ic_duck, foodIcon("duck_leg", "poultry"))
        assertEquals(R.drawable.ic_drumstick, foodIcon("chicken_whole", "poultry"))
    }

    @Test
    fun ownFoodsUseTheNeutralIcon() {
        assertEquals(foodCategoryIcon("custom"), foodIcon("duck_mine", "custom"))
    }
}
