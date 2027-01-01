package io.github.astridstarr.cartridges.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CartridgesDatabaseMigrationTest {
    @Test
    fun migration1To2_matchesExportedRoomV2SchemaExactly() {
        val migration = CartridgesDatabase.MIGRATION_1_2
        assertEquals(1, migration.startVersion)
        assertEquals(2, migration.endVersion)

        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                statements += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

        migration.migrate(db)

        assertEquals(6, statements.size)
        val normalizedCreate = normalizeSql(statements[0])
            .replace("CREATE TABLE IF NOT EXISTS `games_new`", "CREATE TABLE IF NOT EXISTS `\${TABLE_NAME}`")

        val schemaFile = listOf(
            File("schemas/io.github.astridstarr.cartridges.data.local.CartridgesDatabase/2.json"),
            File("app/schemas/io.github.astridstarr.cartridges.data.local.CartridgesDatabase/2.json")
        ).first { it.exists() }
        val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val entity = root["database"]!!.jsonObject["entities"]!!.jsonArray.single().jsonObject
        val expectedCreateSql = normalizeSql(entity["createSql"]!!.jsonPrimitive.content)

        assertEquals(
            "MIGRATION_1_2 CREATE TABLE DDL must match Room's exported 2.json schema",
            expectedCreateSql,
            normalizedCreate
        )

        val expectedIndices = entity["indices"]!!.jsonArray.map { index ->
            normalizeSql(
                index.jsonObject["createSql"]!!.jsonPrimitive.content
                    .replace("\${TABLE_NAME}", "games")
            )
        }
        val actualIndices = listOf(normalizeSql(statements[4]), normalizeSql(statements[5]))
        assertEquals(expectedIndices, actualIndices)

        assertTrue(statements[1].contains("INSERT INTO `games_new`"))
        assertTrue(statements[1].contains("NULL, '[]', '[]', NULL"))
        assertEquals("DROP TABLE `games`", statements[2])
        assertEquals("ALTER TABLE `games_new` RENAME TO `games`", statements[3])
    }

    @Test
    fun migration2To3_addsReleaseDateEpochSecColumn() {
        val migration = CartridgesDatabase.MIGRATION_2_3
        assertEquals(2, migration.startVersion)
        assertEquals(3, migration.endVersion)

        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                statements += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

        migration.migrate(db)

        assertEquals(
            listOf("ALTER TABLE `games` ADD COLUMN `releaseDateEpochSec` INTEGER"),
            statements
        )
    }

    @Test
    fun migration3To4_addsVideosColumn() {
        val migration = CartridgesDatabase.MIGRATION_3_4
        assertEquals(3, migration.startVersion)
        assertEquals(4, migration.endVersion)

        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                statements += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

        migration.migrate(db)

        assertEquals(
            listOf("ALTER TABLE `games` ADD COLUMN `videos` TEXT NOT NULL DEFAULT '[]'"),
            statements
        )
    }

    @Test
    fun migration4To5_addsIgdbUrlColumn() {
        val migration = CartridgesDatabase.MIGRATION_4_5
        assertEquals(4, migration.startVersion)
        assertEquals(5, migration.endVersion)

        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                statements += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

        migration.migrate(db)

        assertEquals(
            listOf("ALTER TABLE `games` ADD COLUMN `igdbUrl` TEXT"),
            statements
        )
    }

    private fun normalizeSql(sql: String): String =
        sql.trim()
            .replace(Regex("\\s+"), " ")
            .replace("( ", "(")
            .replace(" )", ")")
}
