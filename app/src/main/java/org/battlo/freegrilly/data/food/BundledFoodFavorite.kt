package org.battlo.freegrilly.data.food

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bundled_food_favorites")
data class BundledFoodFavorite(@PrimaryKey val id: String)
