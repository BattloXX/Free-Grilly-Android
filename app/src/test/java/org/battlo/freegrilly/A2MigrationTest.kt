package org.battlo.freegrilly

import org.battlo.freegrilly.data.food.FoodDatabase
import org.battlo.freegrilly.data.history.HistoryDatabase
import org.battlo.freegrilly.data.history.SESSION_SUMMARIES_SQL
import org.junit.Assert.*
import org.junit.Test
import java.sql.DriverManager

class A2MigrationTest {
    @Test
    fun `food migration preserves custom foods and enables decimal temperatures and bundled favorites`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                sql.execute("""
                    CREATE TABLE custom_foods (
                        id TEXT NOT NULL PRIMARY KEY, nameDe TEXT NOT NULL, nameEn TEXT NOT NULL,
                        category TEXT NOT NULL, icon TEXT NOT NULL, targetC INTEGER NOT NULL, minC INTEGER,
                        isFavorite INTEGER NOT NULL, createdAt INTEGER NOT NULL
                    )
                """.trimIndent())
                sql.execute("INSERT INTO custom_foods VALUES ('custom-1', 'Lachs', 'Salmon', 'fish', '🐟', 63, 55, 1, 123)")
                sql.execute("INSERT INTO custom_foods VALUES ('custom-2', 'Brot', 'Bread', 'custom', '🍞', 93, NULL, 0, 124)")
                FoodDatabase.migration1To2Sql.forEach { sql.execute(it) }

                sql.executeQuery("SELECT * FROM custom_foods ORDER BY id").use { rows ->
                    assertTrue(rows.next())
                    assertEquals("custom-1", rows.getString("id"))
                    assertEquals("Lachs", rows.getString("nameDe"))
                    assertEquals("Salmon", rows.getString("nameEn"))
                    assertEquals("fish", rows.getString("category"))
                    assertEquals("🐟", rows.getString("icon"))
                    assertEquals(63f, rows.getFloat("targetC"), 0f)
                    assertEquals(55f, rows.getFloat("minC"), 0f)
                    assertEquals(1, rows.getInt("isFavorite"))
                    assertEquals(123L, rows.getLong("createdAt"))
                    assertTrue(rows.next())
                    assertNull(rows.getObject("minC"))
                    assertFalse(rows.next())
                }
                sql.execute("UPDATE custom_foods SET targetC = 63.5 WHERE id = 'custom-1'")
                sql.executeQuery("SELECT targetC, typeof(targetC) FROM custom_foods WHERE id = 'custom-1'").use { rows ->
                    assertTrue(rows.next())
                    assertEquals(63.5f, rows.getFloat(1), 0f)
                    assertEquals("real", rows.getString(2))
                }
                sql.execute("INSERT INTO bundled_food_favorites VALUES ('fish_salmon')")
                sql.executeQuery("SELECT id FROM bundled_food_favorites").use { rows ->
                    assertTrue(rows.next())
                    assertEquals("fish_salmon", rows.getString(1))
                }
            }
        }
    }

    @Test
    fun `history migration preserves sessions and readings and supports summaries and cascading deletion`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                sql.execute("PRAGMA foreign_keys = ON")
                sql.execute("""
                    CREATE TABLE cook_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, deviceId TEXT NOT NULL,
                        deviceName TEXT NOT NULL, startedAt INTEGER NOT NULL, endedAt INTEGER
                    )
                """.trimIndent())
                sql.execute("""
                    CREATE TABLE temp_samples (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL,
                        probeId INTEGER NOT NULL, tsMs INTEGER NOT NULL, tempCx10 INTEGER NOT NULL,
                        FOREIGN KEY (sessionId) REFERENCES cook_sessions (id) ON DELETE CASCADE
                    )
                """.trimIndent())
                sql.execute("CREATE UNIQUE INDEX index_temp_samples_sessionId_probeId_tsMs ON temp_samples (sessionId, probeId, tsMs)")
                sql.execute("INSERT INTO cook_sessions VALUES (7, 'a', 'Grill', 100, 800)")
                sql.execute("INSERT INTO cook_sessions VALUES (8, 'a', 'Grill', 900, NULL)")
                sql.execute("INSERT INTO temp_samples VALUES (1, 7, 1, 200, 620), (2, 7, 2, 700, 815)")
                sql.execute(HistoryDatabase.ADD_FIRMWARE_SESSION_ID)
                sql.execute(HistoryDatabase.CREATE_FIRMWARE_SESSION_INDEX)
                sql.execute("UPDATE cook_sessions SET firmwareSessionId = 'cook7' WHERE id = 7")
                HistoryDatabase.migration2To3Sql.forEach { sql.execute(it) }

                sql.executeQuery(SESSION_SUMMARIES_SQL).use { rows ->
                    assertTrue(rows.next())
                    assertEquals(8L, rows.getLong("id"))
                    assertNull(rows.getObject("maxCx10"))
                    assertTrue(rows.next())
                    assertEquals(7L, rows.getLong("id"))
                    assertEquals("Grill", rows.getString("deviceName"))
                    assertEquals("cook7", rows.getString("firmwareSessionId"))
                    assertEquals(800L, rows.getLong("endedAt"))
                    assertEquals(200L, rows.getLong("firstMs"))
                    assertEquals(700L, rows.getLong("lastMs"))
                    assertEquals(815, rows.getInt("maxCx10"))
                    assertNull(rows.getString("title"))
                    assertNull(rows.getString("note"))
                    assertFalse(rows.next())
                }
                sql.execute("INSERT INTO session_probes VALUES (7, 1, 'Steak', 63.5, 58.5), (8, 1, 'Lachs', NULL, NULL)")
                sql.execute("UPDATE cook_sessions SET title = 'Abendessen', note = 'Gut gelungen' WHERE id = 7")
                sql.execute("DELETE FROM cook_sessions WHERE id = 7")
                sql.executeQuery("SELECT sessionId FROM session_probes").use { rows ->
                    assertTrue(rows.next())
                    assertEquals(8L, rows.getLong(1))
                    assertFalse(rows.next())
                }
                sql.executeQuery("SELECT * FROM temp_samples WHERE sessionId = 7").use { rows ->
                    assertFalse(rows.next())
                }
            }
        }
    }
}
