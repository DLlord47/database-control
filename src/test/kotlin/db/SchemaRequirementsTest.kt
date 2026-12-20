package db

import db.exception.DataIntegrityException
import db.model.CreateEquipmentCommand
import db.model.RegisterUserCommand
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.sql.SQLException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SchemaRequirementsTest {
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
    fun `timestamp columns are timezone aware and sessions use UTC`() {
        assertEquals("+00:00", db.queryString("SELECT @@session.time_zone"))

        assertTimestampColumn("users", "registration_datetime", nullable = false)
        assertTimestampColumn("log_entries", "log_datetime", nullable = false)
        assertTimestampColumn("equipment", "written_off_at", nullable = true)

        // 12:30 in UTC+3 is stored and returned as 09:30 UTC.
        val registrationTime = OffsetDateTime.of(2024, 3, 1, 12, 30, 0, 0, ZoneOffset.ofHours(3))
        val user =
            db.userService.register(
                RegisterUserCommand(
                    name = "Пользователь с часовым поясом",
                    email = "timezone@example.com",
                    position = "Инженер",
                    role = "User",
                    registrationDateTime = registrationTime,
                ),
            )
        val loaded = db.userService.findById(user.id)
        assertNotNull(loaded)
        assertEquals(utc(2024, 3, 1, 9, 30), loaded.registrationDateTime)
        assertEquals(registrationTime.toInstant(), loaded.registrationDateTime.toInstant())

        // The same conversion works for log entries created through a stored procedure.
        val logTime = OffsetDateTime.of(2024, 4, 1, 14, 0, 0, 0, ZoneOffset.ofHours(5))
        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = "Ноутбук",
                    category = "ПК",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("1000.00"),
                    location = "склад",
                    responsiblePerson = admin.id,
                    operation = "Приобретение",
                    logDateTime = logTime,
                ),
            )
        val log = db.logService.getById(created.logId)
        assertNotNull(log)
        assertEquals(utc(2024, 4, 1, 9, 0), log.logDateTime)
    }

    @Test
    fun `numeric columns are unsigned and money is stored with two decimal places`() {
        assertTrue(db.columnType("equipment", "price").contains("decimal(12,2) unsigned"))
        assertTrue(db.columnType("equipment", "is_used").contains("tinyint(1) unsigned"))

        assertFailsWith<SQLException> { db.insertEquipmentRaw(price = BigDecimal("-0.01")) }
        assertFailsWith<SQLException> { db.insertEquipmentRaw(isUsed = -1) }
        assertEquals(0, db.count("equipment"))

        val roundedId = UUID.randomUUID()
        db.insertEquipmentRaw(id = roundedId, price = BigDecimal("100.999"))
        val stored = db.equipment.findById(roundedId)
        assertNotNull(stored)
        assertEquals(0, stored.price.compareTo(BigDecimal("101.00")), "price=${stored.price}")
        assertEquals(2, stored.price.scale())
    }

    @Test
    fun `enum values live in dictionary tables with foreign keys`() {
        assertEquals(listOf("ACTIVE", "WRITTEN_OFF"), db.queryStrings("SELECT name FROM equipment_statuses ORDER BY name"))
        assertEquals(3, db.count("roles"))
        assertEquals(5, db.count("categories"))

        assertFalse(db.checkConstraintExists("roles", "chk_roles_name"))
        assertFalse(db.checkConstraintExists("categories", "chk_categories_name"))
        assertFalse(db.checkConstraintExists("equipment", "chk_equipment_status"))
        assertTrue(db.foreignKeyExists("equipment", "fk_equipment_status", "equipment_statuses"))

        assertFailsWith<SQLException> {
            db.executeSql(
                "INSERT INTO equipment (id, equipment, category, guarantee_date, price, location, " +
                    "responsible_person, status) VALUES (?, 'Тест', 'Монитор', ?, 10.00, 'склад', ?, 'BROKEN')",
                UUID.randomUUID().toString(),
                java.sql.Date.valueOf(LocalDate.of(2028, 1, 1)),
                admin.id.toString(),
            )
        }
        assertEquals(0, db.count("equipment"))
    }

    @Test
    fun `email format is validated by the database`() {
        val validEmails =
            listOf(
                "petrov@example.com",
                "o'hara@example.com",
                "user+tag@sub.example.co.uk",
            )
        validEmails.forEach { email ->
            val user = db.createUser(email = email)
            assertEquals(email, user.email)
        }

        val invalidEmails =
            listOf(
                "not-an-email",
                "user@",
                "@example.com",
                "user@example",
                "user@example.c",
                "user name@example.com",
                "user@@example.com",
            )
        invalidEmails.forEach { email ->
            assertFailsWith<DataIntegrityException>("Email must be rejected: $email") {
                db.userService.register(
                    RegisterUserCommand(
                        name = "Некорректный email",
                        email = email,
                        position = "Инженер",
                        role = "User",
                    ),
                )
            }
            assertFailsWith<SQLException>("Raw insert must be rejected: $email") {
                db.executeSql(
                    "INSERT INTO users (id, name, registration_datetime, email, position, role_name) " +
                        "VALUES (?, 'Тест', UTC_TIMESTAMP(6), ?, 'Инженер', 'User')",
                    UUID.randomUUID().toString(),
                    email,
                )
            }
        }
        assertEquals(validEmails.size + 1, db.count("users"))
    }

    private fun assertTimestampColumn(
        table: String,
        column: String,
        nullable: Boolean,
    ) {
        val info = db.columnInfo(table, column)
        assertEquals("timestamp", info["data_type"], "data_type for $table.$column")
        assertEquals("6", info["datetime_precision"], "precision for $table.$column")
        assertEquals(if (nullable) "YES" else "NO", info["is_nullable"], "nullability for $table.$column")
    }

    private fun DbModule.columnInfo(
        table: String,
        column: String,
    ): Map<String, String?> =
        database.read { connection ->
            connection
                .prepareStatement(
                    "SELECT data_type, column_type, datetime_precision, is_nullable " +
                        "FROM information_schema.columns " +
                        "WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                ).use { statement ->
                    statement.setString(1, table)
                    statement.setString(2, column)
                    statement.executeQuery().use { resultSet ->
                        check(resultSet.next()) { "Column $table.$column not found" }
                        mapOf(
                            "data_type" to resultSet.getString("data_type"),
                            "column_type" to resultSet.getString("column_type"),
                            "datetime_precision" to resultSet.getString("datetime_precision"),
                            "is_nullable" to resultSet.getString("is_nullable"),
                        )
                    }
                }
        }

    private fun DbModule.columnType(
        table: String,
        column: String,
    ): String = columnInfo(table, column)["column_type"].orEmpty().lowercase()

    private fun DbModule.checkConstraintExists(
        table: String,
        constraintName: String,
    ): Boolean =
        queryInt(
            "SELECT COUNT(*) FROM information_schema.table_constraints " +
                "WHERE constraint_schema = DATABASE() AND table_name = ? " +
                "AND constraint_name = ? AND constraint_type = 'CHECK'",
            table,
            constraintName,
        ) > 0

    private fun DbModule.foreignKeyExists(
        table: String,
        constraintName: String,
        referencedTable: String,
    ): Boolean =
        queryInt(
            "SELECT COUNT(*) FROM information_schema.referential_constraints rc " +
                "JOIN information_schema.table_constraints tc " +
                "ON tc.constraint_schema = rc.constraint_schema " +
                "AND tc.constraint_name = rc.constraint_name " +
                "WHERE rc.constraint_schema = DATABASE() AND tc.table_name = ? " +
                "AND rc.constraint_name = ? AND rc.referenced_table_name = ?",
            table,
            constraintName,
            referencedTable,
        ) > 0

    private fun DbModule.queryInt(
        sql: String,
        vararg parameters: String,
    ): Int =
        database.read { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeQuery().use { resultSet ->
                    resultSet.next()
                    resultSet.getInt(1)
                }
            }
        }

    private fun DbModule.queryString(sql: String): String =
        database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { resultSet ->
                    resultSet.next()
                    resultSet.getString(1)
                }
            }
        }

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

    private fun DbModule.insertEquipmentRaw(
        id: UUID = UUID.randomUUID(),
        price: BigDecimal = BigDecimal("100.00"),
        isUsed: Int = 0,
    ) {
        executeSql(
            "INSERT INTO equipment (id, equipment, category, guarantee_date, price, location, " +
                "responsible_person, user_id, is_used) VALUES (?, 'Тестовое оборудование', 'Монитор', ?, ?, 'склад', ?, NULL, ?)",
            id.toString(),
            java.sql.Date.valueOf(LocalDate.of(2028, 1, 1)),
            price,
            admin.id.toString(),
            isUsed,
        )
    }

    private fun DbModule.executeSql(
        sql: String,
        vararg parameters: Any?,
    ) {
        database.read { connection ->
            connection.prepareStatement(sql).use { statement ->
                parameters.forEachIndexed { index, value ->
                    statement.setObject(index + 1, value)
                }
                statement.executeUpdate()
            }
        }
    }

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
