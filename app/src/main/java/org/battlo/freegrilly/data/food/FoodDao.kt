package org.battlo.freegrilly.data.food

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface FoodDao {
    @Query("SELECT * FROM custom_foods ORDER BY isFavorite DESC, nameDe ASC")
    fun getAll(): Flow<List<FoodEntity>>

    @Insert
    suspend fun insert(food: FoodEntity)

    @Query("""
        UPDATE custom_foods SET nameDe = :nameDe, nameEn = :nameEn, targetC = :targetC, minC = :minC
        WHERE id = :id
    """)
    suspend fun update(id: String, nameDe: String, nameEn: String, targetC: Float, minC: Float?): Int

    @Query("UPDATE custom_foods SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: String, fav: Boolean)

    @Query("DELETE FROM custom_foods WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT id FROM bundled_food_favorites")
    fun getBundledFavoriteIds(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addBundledFavorite(favorite: BundledFoodFavorite)

    @Query("DELETE FROM bundled_food_favorites WHERE id = :id")
    suspend fun deleteBundledFavorite(id: String)
}
