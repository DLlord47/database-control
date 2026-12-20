package db

import db.config.DatabaseConfig
import db.model.RegisterUserCommand
import db.model.User
import java.time.LocalDateTime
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

internal fun DbModule.createUser(
    name: String = "Иванов Иван Иванович",
    email: String = "user-${UUID.randomUUID()}@example.com",
    position: String = "Инженер",
    role: String = "User",
    registrationDateTime: LocalDateTime = LocalDateTime.of(2024, 1, 15, 10, 0),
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
