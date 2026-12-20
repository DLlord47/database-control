package db.service

import db.Database
import db.exception.DuplicateEmailException
import db.isDuplicateKey
import db.mapSqlException
import db.model.RegisterUserCommand
import db.model.User
import db.repository.UserRepository
import java.sql.SQLException
import java.time.temporal.ChronoUnit
import java.util.UUID

class UserService internal constructor(
    private val database: Database,
    private val users: UserRepository,
) {
    fun register(command: RegisterUserCommand): User {
        val user =
            User(
                id = UUID.randomUUID(),
                name = command.name.trim(),
                registrationDateTime = command.registrationDateTime.truncatedTo(ChronoUnit.MICROS),
                email = command.email.trim().lowercase(),
                position = command.position.trim(),
                role = command.role,
            )
        try {
            return database.transaction { connection ->
                if (users.findByEmail(connection, user.email) != null) {
                    throw DuplicateEmailException(user.email)
                }
                try {
                    users.insert(connection, user)
                } catch (error: SQLException) {
                    if (error.isDuplicateKey()) {
                        throw DuplicateEmailException(user.email, error)
                    }
                    throw error
                }
                user
            }
        } catch (error: SQLException) {
            throw mapSqlException(error)
        }
    }

    fun findById(id: UUID): User? = users.findById(id)

    fun findByEmail(email: String): User? = users.findByEmail(email.trim().lowercase())

    fun listSorted(): List<User> = users.listSorted()
}
