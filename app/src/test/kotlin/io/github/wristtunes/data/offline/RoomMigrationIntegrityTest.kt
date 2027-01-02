package io.github.wristtunes.data.offline

import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

class RoomMigrationIntegrityTest {

    private fun loadSchema(version: Int): kotlinx.serialization.json.JsonObject {
        val candidates = listOf(
            File("schemas/io.github.wristtunes.data.offline.WristTunesDatabase/$version.json"),
            File("app/schemas/io.github.wristtunes.data.offline.WristTunesDatabase/$version.json")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate Room schema $version.json from ${File(".").absolutePath}")
        return Json.parseToJsonElement(file.readText()).jsonObject["database"]!!.jsonObject
    }

    private fun captureMigrationSql(migration: androidx.room.migration.Migration): List<String> {
        val statements = mutableListOf<String>()
        val proxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                statements.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase
        migration.migrate(proxy)
        return statements
    }

    @Test
    fun `exported Room schemas 1 through 4 have monotonic versions and non-empty identity hashes`() {
        val hashes = mutableSetOf<String>()
        for (version in 1..4) {
            val db = loadSchema(version)
            assertEquals(version, db["version"]!!.jsonPrimitive.int)
            val hash = db["identityHash"]!!.jsonPrimitive.content
            assertTrue("Schema v$version identityHash must not be blank", hash.isNotBlank())
            assertTrue("Schema v$version identityHash should be unique", hashes.add(hash))
        }
    }

    @Test
    fun `migrations 1 to 2, 2 to 3, and 3 to 4 are non-destructive and match exported schema tables and columns`() {
        val schema1 = loadSchema(1)
        val schema2 = loadSchema(2)
        val schema3 = loadSchema(3)
        val schema4 = loadSchema(4)

        val sql1to2 = captureMigrationSql(WristTunesDatabase.MIGRATION_1_2)
        val sql2to3 = captureMigrationSql(WristTunesDatabase.MIGRATION_2_3)
        val sql3to4 = captureMigrationSql(WristTunesDatabase.MIGRATION_3_4)
        val allSql = sql1to2 + sql2to3 + sql3to4

        allSql.forEach { sql ->
            assertFalse("Unexpected DROP in migration: $sql", sql.contains("DROP TABLE", ignoreCase = true))
            assertFalse("Unexpected DELETE in migration: $sql", sql.contains("DELETE FROM", ignoreCase = true))
        }

        // Verify 1 -> 2 added offline_tracks columns match schema 2.json.
        val v2TrackCols = tableColumns(schema2, "offline_tracks")
        assertTrue(sql1to2.any { it.contains("ADD COLUMN `audio_codec` TEXT") })
        assertTrue(sql1to2.any { it.contains("ADD COLUMN `bitrate_kbps` INTEGER") })
        assertTrue(sql1to2.any { it.contains("ADD COLUMN `gain_db` REAL") })
        assertEquals("TEXT", v2TrackCols["audio_codec"])
        assertEquals("INTEGER", v2TrackCols["bitrate_kbps"])
        assertEquals("REAL", v2TrackCols["gain_db"])

        // Verify 2 -> 3 added user_rating and created all v3 tables with every column present.
        assertTrue(sql2to3.any { it.contains("ADD COLUMN `user_rating` REAL") })
        val v3NewTables = listOf("saved_queue_items", "saved_playback_state", "pending_scrobbles", "pending_ratings")
        for (table in v3NewTables) {
            val createStmt = sql2to3.firstOrNull { it.contains("CREATE TABLE IF NOT EXISTS `$table`") }
                ?: error("Missing CREATE TABLE for $table in MIGRATION_2_3")
            for ((colName, affinity) in tableColumns(schema3, table)) {
                assertTrue(
                    "Column `$colName` $affinity missing in MIGRATION_2_3 for $table",
                    createStmt.contains("`$colName` $affinity")
                )
            }
        }

        // Verify 3 -> 4 created recent_played_tracks with every column matching schema 4.json.
        val v4Create = sql3to4.single()
        assertTrue(v4Create.contains("CREATE TABLE IF NOT EXISTS `recent_played_tracks`"))
        for ((colName, affinity) in tableColumns(schema4, "recent_played_tracks")) {
            assertTrue(
                "Column `$colName` $affinity missing in MIGRATION_3_4",
                v4Create.contains("`$colName` $affinity")
            )
        }

        // Verify every table in v4 is accounted for across v1 + migrations.
        val v1Tables = tableNames(schema1)
        val v4Tables = tableNames(schema4)
        val expectedFromV1PlusMigrations = v1Tables + v3NewTables + "recent_played_tracks"
        assertEquals(v4Tables, expectedFromV1PlusMigrations)

        // Verify primary keys on newly created tables match schema notNull expectations.
        val recentEntity = schema4["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == "recent_played_tracks" }
        val ratingKeyField = recentEntity["fields"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["columnName"]!!.jsonPrimitive.content == "rating_key" }
        assertTrue(ratingKeyField["notNull"]!!.jsonPrimitive.boolean)
    }

    private fun tableNames(db: kotlinx.serialization.json.JsonObject): Set<String> =
        db["entities"]!!.jsonArray
            .map { it.jsonObject["tableName"]!!.jsonPrimitive.content }
            .toSet()

    private fun tableColumns(
        db: kotlinx.serialization.json.JsonObject,
        tableName: String
    ): Map<String, String> {
        val entity = db["entities"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tableName"]!!.jsonPrimitive.content == tableName }
        return entity["fields"]!!.jsonArray.associate { field ->
            val obj = field.jsonObject
            obj["columnName"]!!.jsonPrimitive.content to obj["affinity"]!!.jsonPrimitive.content
        }
    }
}
