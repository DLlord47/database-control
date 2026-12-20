package db

import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TransactionTest {
    private lateinit var db: DbModule
    private lateinit var admin: User

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
        admin = db.createUser(name = "Администратор", role = "Admin")
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `transaction commits changes when block returns normally`() {
        val newUser = newUser("Коммит")

        db.database.transaction { connection ->
            db.users.insert(connection, newUser)
        }

        assertEquals(newUser, db.userService.findById(newUser.id))
        assertEquals(2, db.count("users"))
    }

    @Test
    fun `transaction rolls back changes when block throws`() {
        val newUser = newUser("Откат")

        assertFailsWith<IllegalStateException> {
            db.database.transaction { connection ->
                db.users.insert(connection, newUser)
                throw IllegalStateException("simulated failure")
            }
        }

        assertNull(db.userService.findById(newUser.id))
        assertEquals(1, db.count("users"))
        assertNotNull(db.userService.findById(admin.id))
    }

    @Test
    fun `transaction rolls back on SQL error and pool connection stays usable`() {
        val invalidUser = newUser("Ошибка").copy(role = "UnknownRole")

        assertFailsWith<SQLException> {
            db.database.transaction { connection ->
                db.users.insert(connection, invalidUser)
            }
        }
        assertNull(db.userService.findById(invalidUser.id))
        assertEquals(1, db.count("users"))

        val validUser = db.createUser(name = "После отката", email = "after-rollback@example.com")
        assertNotNull(db.userService.findById(validUser.id))
        assertEquals(2, db.count("users"))
    }

    @Test
    fun `transaction commits several operations atomically`() {
        val first = newUser("Первый")
        val second = newUser("Второй")

        db.database.transaction { connection ->
            db.users.insert(connection, first)
            db.users.insert(connection, second)
        }

        assertNotNull(db.userService.findById(first.id))
        assertNotNull(db.userService.findById(second.id))
        assertEquals(3, db.count("users"))
    }

    @Test
    fun `transaction rolls back all operations when one of them fails`() {
        val first = newUser("Первый")
        val second = newUser("Второй").copy(role = "UnknownRole")

        assertFailsWith<SQLException> {
            db.database.transaction { connection ->
                db.users.insert(connection, first)
                db.users.insert(connection, second)
            }
        }

        assertNull(db.userService.findById(first.id))
        assertNull(db.userService.findById(second.id))
        assertEquals(1, db.count("users"))
    }

    private fun newUser(name: String): User =
        User(
            id = UUID.randomUUID(),
            name = name,
            registrationDateTime = LocalDateTime.of(2024, 1, 1, 10, 0),
            email = "tx-${UUID.randomUUID()}@example.com",
            position = "Инженер",
            role = "User",
        )

    private fun DbModule.count(table: String): Int =
        database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT COUNT(*) FROM $table").use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
}
