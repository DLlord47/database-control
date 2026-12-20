package db

import db.config.DatabaseConfig
import db.model.RegisterUserCommand
import db.model.User
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

internal object TestDatabase {
    val config: DatabaseConfig by lazy { DatabaseConfig.forTest() }

    /**
     * Ensures the dedicated test database is migrated to the latest version,
     * clears all application data and returns a connected module.
     * Only databases ending with `_test` can be used (checked by the migrator).
     */
    fun freshModule(config: DatabaseConfig = this.config): DbModule {
        DatabaseMigrator.migrate(config)
        val module = DbModule.connect(config, migrate = false)
        try {
            module.database.transaction { connection ->
                connection.createStatement().use { statement ->
                    statement.executeUpdate("DELETE FROM log_entries")
                    statement.executeUpdate("DELETE FROM equipment")
                    statement.executeUpdate("DELETE FROM users")
                }
            }
        } catch (error: Throwable) {
            module.close()
            throw error
        }
        return module
    }
}

internal fun utc(
    year: Int,
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
    second: Int = 0,
    nanoOfSecond: Int = 0,
): OffsetDateTime = OffsetDateTime.of(year, month, day, hour, minute, second, nanoOfSecond, ZoneOffset.UTC)

internal fun DbModule.createUser(
    name: String = "Иванов Иван Иванович",
    email: String = "user-${UUID.randomUUID()}@example.com",
    position: String = "Инженер",
    role: String = "User",
    registrationDateTime: OffsetDateTime = utc(2024, 1, 15, 10, 0),
): User =
    userService.register(
        RegisterUserCommand(
            name = name,
            email = email,
            position = position,
            role = role,
            registrationDateTime = registrationDateTime,
        ),
    )
