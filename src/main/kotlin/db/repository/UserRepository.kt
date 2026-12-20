package db.repository

import db.Database
import db.model.User
import java.sql.Connection
import java.util.UUID

class UserRepository internal constructor(
    private val database: Database,
) {
    fun findById(id: UUID): User? = database.read { connection -> findById(connection, id) }

    fun findById(
        connection: Connection,
        id: UUID,
    ): User? =
        connection
            .prepareStatement(
                "SELECT id, name, registration_datetime, email, position, role_name FROM users WHERE id = ?",
            ).use { statement ->
                statement.setString(1, id.toString())
                statement.executeQuery().use { resultSet ->
                    if (resultSet.next()) resultSet.toUser() else null
                }
            }

    fun findByEmail(email: String): User? = database.read { connection -> findByEmail(connection, email) }

    fun findByEmail(
        connection: Connection,
        email: String,
    ): User? =
        connection
            .prepareStatement(
                "SELECT id, name, registration_datetime, email, position, role_name FROM users WHERE email = ?",
            ).use { statement ->
                statement.setString(1, email)
                statement.executeQuery().use { resultSet ->
                    if (resultSet.next()) resultSet.toUser() else null
                }
            }

    fun listSorted(): List<User> = database.read { connection -> listSorted(connection) }

    fun listSorted(connection: Connection): List<User> =
        connection
            .prepareStatement(
                "SELECT id, name, registration_datetime, email, position, role_name " +
                    "FROM users ORDER BY name ASC, id ASC",
            ).use { statement ->
                statement.executeQuery().use { resultSet ->
                    buildList {
                        while (resultSet.next()) {
                            add(resultSet.toUser())
                        }
                    }
                }
            }

    fun insert(
        connection: Connection,
        user: User,
    ) {
        connection
            .prepareStatement(
                "INSERT INTO users (id, name, registration_datetime, email, position, role_name) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
            ).use { statement ->
                statement.setString(1, user.id.toString())
                statement.setString(2, user.name)
                statement.setOffsetDateTime(3, user.registrationDateTime)
                statement.setString(4, user.email)
                statement.setString(5, user.position)
                statement.setString(6, user.role)
                statement.executeUpdate()
            }
    }
}
