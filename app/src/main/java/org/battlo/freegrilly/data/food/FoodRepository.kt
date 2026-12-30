package org.battlo.freegrilly.data.food

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FoodRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val foodDao: FoodDao,
) {
    private val jsonParser = Json { ignoreUnknownKeys = true }
    private val loadMutex = Mutex()
    private val loadedFoods = MutableStateFlow<List<FoodItem>?>(null)

    val bundledFoods = loadedFoods.asStateFlow()
    val customFoods = foodDao.getAll()
    val bundledFavoriteIds = foodDao.getBundledFavoriteIds()

    suspend fun loadBundledFoods() = loadMutex.withLock {
        if (loadedFoods.value != null) return@withLock
        loadedFoods.value = withContext(Dispatchers.IO) {
            val json = context.assets.open("foods.json").bufferedReader().use { it.readText() }
            jsonParser.decodeFromString<List<FoodItem>>(json)
        }
    }

    suspend fun saveCustomFood(food: FoodEntity?, name: String, language: String, temperatures: FoodTemperatures) {
        if (food == null) {
            foodDao.insert(FoodEntity(
                id = UUID.randomUUID().toString(),
                nameDe = name,
                nameEn = name,
                category = "custom",
                targetC = temperatures.targetC,
                minC = temperatures.minC,
            ))
        } else {
            val sameName = food.nameDe == food.nameEn
            val nameDe = if (sameName || language == "de") name else food.nameDe
            val nameEn = if (sameName || language == "en") name else food.nameEn
            check(foodDao.update(food.id, nameDe, nameEn, temperatures.targetC, temperatures.minC) == 1)
        }
    }

    suspend fun deleteCustomFood(id: String) = foodDao.deleteById(id)

    suspend fun setFavorite(id: String, custom: Boolean, favorite: Boolean) {
        when {
            custom -> foodDao.setFavorite(id, favorite)
            favorite -> foodDao.addBundledFavorite(BundledFoodFavorite(id))
            else -> foodDao.deleteBundledFavorite(id)
        }
    }
}
