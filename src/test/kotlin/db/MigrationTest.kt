package db

import db.config.DatabaseConfig
import org.junit.jupiter.api.Test
import java.sql.SQLException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MigrationTest {
    private val config: DatabaseConfig = TestDatabase.config

    @Test
    fun `initial deployment creates normalized schema and reference data`() {
        val migrations = DatabaseMigrator.cleanAndMigrateForTest(config)
        assertEquals(4, migrations)

        DbModule.connect(config, migrate = false).use { module ->
            val tables =
                module
                    .queryStrings(
                        "SELECT table_name FROM information_schema.tables " +
                            "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'",
                    ).toSet()
            assertTrue(
                tables.containsAll(
                    setOf(
                        "roles",
                        "categories",
                        "equipment_statuses",
                        "users",
                        "equipment",
                        "log_entries",
                    ),
                ),
                "Unexpected tables: $tables",
            )

            val roles = module.queryStrings("SELECT name FROM roles ORDER BY name")
            assertEquals(listOf("Admin", "Manager", "User"), roles)

            val categories = module.queryStrings("SELECT name FROM categories ORDER BY name")
            assertEquals(5, categories.size)

            val statuses = module.queryStrings("SELECT name FROM equipment_statuses ORDER BY name")
            assertEquals(listOf("ACTIVE", "WRITTEN_OFF"), statuses)

            val procedures =
                module
                    .queryStrings(
                        "SELECT routine_name FROM information_schema.routines " +
                            "WHERE routine_schema = DATABASE() AND routine_type = 'PROCEDURE'",
                    ).toSet()
            assertEquals(
                setOf(
                    "sp_create_equipment_with_log",
                    "sp_write_off_equipment",
                    "sp_get_statistics_by_category",
                    "sp_get_statistics_by_person",
                ),
                procedures,
            )

            assertEquals(0, module.statisticsService.byCategory().size)
            assertEquals(0, module.statisticsService.byPerson().size)
        }
    }

    @Test
    fun `runtime account has no DDL privileges`() {
        TestDatabase.freshModule().use { module ->
            val error =
                assertFailsWith<SQLException> {
                    module.database.read { connection ->
                        connection.createStatement().use { statement ->
                            statement.execute("CREATE TABLE should_not_be_created (id INT)")
                        }
                    }
                }
            assertTrue(
                error.message.orEmpty().contains("denied", ignoreCase = true) ||
                    error.errorCode == 1142,
                "Unexpected error: ${error.message}",
            )
        }
    }

    @Test
    fun `repeated migration is idempotent`() {
        DatabaseMigrator.cleanAndMigrateForTest(config)
        assertEquals(0, DatabaseMigrator.migrate(config))
        assertEquals(0, DatabaseMigrator.migrate(config))
        DbModule.connect(config, migrate = false).use { module ->
            assertEquals(4, module.queryInt("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1"))
        }
    }

    @Test
    fun `database is upgraded from version 1 to the latest version`() {
        DatabaseMigrator.cleanTestDatabase(config)
        assertEquals(1, DatabaseMigrator.migrateTo(config, "1"))

        DbModule.connect(config, migrate = false).use { module ->
            assertFalse(module.columnExists("equipment", "status"))
            assertFalse(module.tableExists("equipment_statuses"))
            assertEquals(
                0,
                module.queryInt("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE()"),
            )
        }

        assertEquals(3, DatabaseMigrator.migrate(config))
        DbModule.connect(config, migrate = false).use { module ->
            assertTrue(module.columnExists("equipment", "status"))
            assertTrue(module.columnExists("equipment", "written_off_at"))
            assertTrue(module.tableExists("equipment_statuses"))
            assertEquals(
                4,
                module.queryInt("SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE()"),
            )
            assertEquals(4, module.queryInt("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1"))
            module.statisticsService.byCategory()
        }
    }

    private fun DbModule.tableExists(table: String): Boolean =
        queryInt(
            "SELECT COUNT(*) FROM information_schema.tables " +
                "WHERE table_schema = DATABASE() AND table_name = '$table'",
        ) > 0

    private fun DbModule.queryStrings(sql: String): List<String> =
        database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { resultSet ->
                    buildList {
                        while (resultSet.next()) {
                            add(resultSet.getString(1))
                        }
                    }
                }
            }
        }

    private fun DbModule.queryInt(sql: String): Int =
        database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }

    private fun DbModule.columnExists(
        table: String,
        column: String,
    ): Boolean =
        database.read { connection ->
            connection
                .prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.columns " +
                        "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.setString(2, column)
                    statement.executeQuery().use { resultSet ->
                        resultSet.next()
                        resultSet.getInt(1) > 0
                    }
                }
        }
}
