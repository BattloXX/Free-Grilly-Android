package org.battlo.freegrilly.data.food

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [FoodEntity::class, BundledFoodFavorite::class], version = 2, exportSchema = false)
abstract class FoodDatabase : RoomDatabase() {
    abstract fun foodDao(): FoodDao

    companion object {
        internal val migration1To2Sql = listOf(
            """
            CREATE TABLE custom_foods_new (
                id TEXT NOT NULL PRIMARY KEY, nameDe TEXT NOT NULL, nameEn TEXT NOT NULL,
                category TEXT NOT NULL, icon TEXT NOT NULL, targetC REAL NOT NULL, minC REAL,
                isFavorite INTEGER NOT NULL, createdAt INTEGER NOT NULL
            )
            """.trimIndent(),
            """
            INSERT INTO custom_foods_new (id, nameDe, nameEn, category, icon, targetC, minC, isFavorite, createdAt)
            SELECT id, nameDe, nameEn, category, icon, targetC, minC, isFavorite, createdAt FROM custom_foods
            """.trimIndent(),
            "DROP TABLE custom_foods",
            "ALTER TABLE custom_foods_new RENAME TO custom_foods",
            "CREATE TABLE bundled_food_favorites (id TEXT NOT NULL PRIMARY KEY)",
        )

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                migration1To2Sql.forEach { db.execSQL(it) }
            }
        }
    }
}
