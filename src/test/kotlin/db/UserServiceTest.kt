package db

import db.exception.DataIntegrityException
import db.exception.DuplicateEmailException
import db.model.RegisterUserCommand
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UserServiceTest {
    private lateinit var db: DbModule

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `registered user is stored, normalized and found by id and email`() {
        val registrationTime = LocalDateTime.of(2024, 3, 1, 12, 30, 15, 123_456_000)
        val user =
            db.userService.register(
                RegisterUserCommand(
                    name = "  Петров Пётр Петрович  ",
                    email = "  PETROV@Example.COM ",
                    position = "  Бухгалтер ",
                    role = "User",
                    registrationDateTime = registrationTime,
                ),
            )

        assertEquals("Петров Пётр Петрович", user.name)
        assertEquals("petrov@example.com", user.email)
        assertEquals("Бухгалтер", user.position)
        assertEquals("User", user.role)
        assertEquals(registrationTime, user.registrationDateTime)

        assertEquals(user, db.userService.findById(user.id))
        assertEquals(user, db.userService.findByEmail("Petrov@EXAMPLE.com"))
        assertNull(db.userService.findById(java.util.UUID.randomUUID()))
    }

    @Test
    fun `users are sorted by name and then by id`() {
        val first = db.createUser(name = "Яковлев Яков", email = "yakovlev@example.com")
        val second = db.createUser(name = "Абрамов Абрам", email = "abramov1@example.com")
        val third = db.createUser(name = "Абрамов Абрам", email = "abramov2@example.com")

        val sorted = db.userService.listSorted()

        assertEquals(listOf("Абрамов Абрам", "Абрамов Абрам", "Яковлев Яков"), sorted.map { it.name })
        val sameNameIds = sorted.filter { it.name == "Абрамов Абрам" }.map { it.id.toString() }
        assertEquals(sameNameIds.sorted(), sameNameIds)
        assertEquals(setOf(first.id, second.id, third.id), sorted.map { it.id }.toSet())
    }

    @Test
    fun `duplicate email is rejected case-insensitively`() {
        val original = db.createUser(email = "duplicate@example.com")

        val error =
            assertFailsWith<DuplicateEmailException> {
                db.userService.register(
                    RegisterUserCommand(
                        name = "Другой Пользователь",
                        email = "DUPLICATE@Example.com",
                        position = "Инженер",
                        role = "User",
                    ),
                )
            }

        assertEquals("duplicate@example.com", error.email)
        assertEquals(1, db.userCount())
        assertNotNull(db.userService.findById(original.id))
    }

    @Test
    fun `invalid role is rejected by the schema`() {
        assertFailsWith<DataIntegrityException> {
            db.userService.register(
                RegisterUserCommand(
                    name = "Неизвестная роль",
                    email = "unknown-role@example.com",
                    position = "Инженер",
                    role = "SuperAdmin",
                ),
            )
        }
        assertEquals(0, db.userCount())
    }

    @Test
    fun `blank user fields are rejected by check constraints`() {
        assertFailsWith<DataIntegrityException> {
            db.userService.register(
                RegisterUserCommand(name = "   ", email = "blank-name@example.com", position = "Инженер", role = "User"),
            )
        }
        assertFailsWith<DataIntegrityException> {
            db.userService.register(
                RegisterUserCommand(name = "Имя", email = "   ", position = "Инженер", role = "User"),
            )
        }
        assertFailsWith<DataIntegrityException> {
            db.userService.register(
                RegisterUserCommand(name = "Имя", email = "blank-position@example.com", position = "  ", role = "User"),
            )
        }
        assertEquals(0, db.userCount())
    }

    private fun DbModule.userCount(): Int =
        database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT COUNT(*) FROM users").use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }
}
