package db

import db.model.CreateEquipmentCommand
import db.model.EquipmentStatus
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.sql.SQLException
import java.sql.Timestamp
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class SchemaConstraintsTest {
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
    fun `equipment check constraints reject invalid data`() {
        assertFailsWith<SQLException> { db.insertEquipmentRaw(price = "-0.01") }
        assertFailsWith<SQLException> { db.insertEquipmentRaw(name = "   ") }
        assertFailsWith<SQLException> { db.insertEquipmentRaw(location = "   ") }
        assertEquals(0, db.count("equipment"))
    }

    @Test
    fun `equipment foreign keys reject unknown references`() {
        assertFailsWith<SQLException> { db.insertEquipmentRaw(category = "Космолет") }
        assertFailsWith<SQLException> { db.insertEquipmentRaw(responsiblePerson = UUID.randomUUID()) }
        assertFailsWith<SQLException> { db.insertEquipmentRaw(userId = UUID.randomUUID(), isUsed = 1) }
        assertEquals(0, db.count("equipment"))
    }

    @Test
    fun `is_used flag must match user_id`() {
        assertFailsWith<SQLException> {
            db.insertEquipmentRaw(userId = admin.id, isUsed = 0)
        }
        assertFailsWith<SQLException> {
            db.insertEquipmentRaw(userId = null, isUsed = 1)
        }

        val unusedId = UUID.randomUUID()
        db.insertEquipmentRaw(id = unusedId, userId = null, isUsed = 0)
        val usedId = UUID.randomUUID()
        db.insertEquipmentRaw(id = usedId, userId = admin.id, isUsed = 1)

        assertEquals(false, db.equipment.findById(unusedId)?.isUsed)
        assertEquals(true, db.equipment.findById(usedId)?.isUsed)
    }

    @Test
    fun `referenced rows cannot be deleted physically`() {
        val equipmentId = UUID.randomUUID()
        db.insertEquipmentRaw(id = equipmentId, responsiblePerson = admin.id)

        assertFailsWith<SQLException> {
            db.executeSql("DELETE FROM users WHERE id = ?", admin.id.toString())
        }
        assertFailsWith<SQLException> {
            db.executeSql("DELETE FROM roles WHERE name = ?", "Admin")
        }
        assertFailsWith<SQLException> {
            db.executeSql("DELETE FROM categories WHERE name = ?", "Монитор")
        }
        assertEquals(1, db.count("users"))
        assertEquals(3, db.count("roles"))
        assertEquals(5, db.count("categories"))
        assertEquals(1, db.count("equipment"))

        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = "Принтер",
                    category = "Принтер",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("100.00"),
                    location = "склад",
                    responsiblePerson = admin.id,
                    operation = "Приобретение",
                ),
            )
        assertFailsWith<SQLException> {
            db.executeSql("DELETE FROM equipment WHERE id = ?", created.equipmentId.toString())
        }
        assertNotNull(db.equipmentService.getById(created.equipmentId))
        assertNotNull(db.logService.getById(created.logId))
        assertEquals(1, db.count("log_entries"))
    }

    @Test
    fun `users enforce unique email, valid role and non blank fields`() {
        val existing = db.createUser(name = "Первый", email = "unique@example.com", role = "User")
        assertNotNull(existing)

        assertFailsWith<SQLException> {
            db.database.read { connection ->
                db.users.insert(
                    connection,
                    User(
                        id = UUID.randomUUID(),
                        name = "Дубликат",
                        registrationDateTime = LocalDateTime.of(2024, 1, 1, 10, 0),
                        email = "UNIQUE@EXAMPLE.COM",
                        position = "Инженер",
                        role = "User",
                    ),
                )
            }
        }
        assertFailsWith<SQLException> {
            db.database.read { connection ->
                db.users.insert(
                    connection,
                    User(
                        id = UUID.randomUUID(),
                        name = "Неверная роль",
                        registrationDateTime = LocalDateTime.of(2024, 1, 1, 10, 0),
                        email = "bad-role@example.com",
                        position = "Инженер",
                        role = "SuperAdmin",
                    ),
                )
            }
        }
        assertFailsWith<SQLException> {
            db.database.read { connection ->
                db.users.insert(
                    connection,
                    User(
                        id = UUID.randomUUID(),
                        name = "   ",
                        registrationDateTime = LocalDateTime.of(2024, 1, 1, 10, 0),
                        email = "blank-name@example.com",
                        position = "Инженер",
                        role = "User",
                    ),
                )
            }
        }
        assertEquals(2, db.count("users"))
    }

    @Test
    fun `write off status and timestamp must be consistent`() {
        val equipmentId = UUID.randomUUID()
        db.insertEquipmentRaw(id = equipmentId)

        assertFailsWith<SQLException> {
            db.executeSql("UPDATE equipment SET status = 'WRITTEN_OFF' WHERE id = ?", equipmentId.toString())
        }
        assertFailsWith<SQLException> {
            db.executeSql(
                "UPDATE equipment SET written_off_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.of(2024, 1, 1, 12, 0)),
                equipmentId.toString(),
            )
        }

        db.executeSql(
            "UPDATE equipment SET status = 'WRITTEN_OFF', written_off_at = ? WHERE id = ?",
            Timestamp.valueOf(LocalDateTime.of(2024, 1, 1, 12, 0)),
            equipmentId.toString(),
        )
        val equipment = db.equipmentService.getById(equipmentId)
        assertNotNull(equipment)
        assertEquals(EquipmentStatus.WRITTEN_OFF, equipment.status)
        assertNotNull(equipment.writtenOffAt)
    }

    @Test
    fun `log entries require existing equipment and non blank operation`() {
        val equipmentId = UUID.randomUUID()
        db.insertEquipmentRaw(id = equipmentId)

        assertFailsWith<SQLException> {
            db.insertLogRaw(UUID.randomUUID(), UUID.randomUUID(), "Операция")
        }
        assertFailsWith<SQLException> {
            db.insertLogRaw(equipmentId, admin.id, "   ")
        }
        assertFailsWith<SQLException> {
            db.insertLogRaw(equipmentId, UUID.randomUUID(), "Операция")
        }

        val logId = UUID.randomUUID()
        db.insertLogRaw(equipmentId, admin.id, "Операция", logId = logId)
        assertNotNull(db.logService.getById(logId))
        assertEquals(1, db.count("log_entries"))
        assertEquals(1, db.count("equipment"))
    }

    private fun DbModule.insertEquipmentRaw(
        id: UUID = UUID.randomUUID(),
        name: String = "Тестовое оборудование",
        category: String = "Монитор",
        price: String = "100.00",
        location: String = "склад",
        responsiblePerson: UUID = admin.id,
        userId: UUID? = null,
        isUsed: Int = if (userId == null) 0 else 1,
    ) {
        executeSql(
            "INSERT INTO equipment (id, equipment, category, guarantee_date, price, location, " +
                "responsible_person, user_id, is_used) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id.toString(),
            name,
            category,
            java.sql.Date.valueOf(LocalDate.of(2028, 1, 1)),
            BigDecimal(price),
            location,
            responsiblePerson.toString(),
            userId?.toString(),
            isUsed,
        )
    }

    private fun DbModule.insertLogRaw(
        equipmentId: UUID,
        responsiblePerson: UUID,
        operation: String,
        logId: UUID = UUID.randomUUID(),
    ) {
        executeSql(
            "INSERT INTO log_entries (id, equipment_id, responsible_person, operation, `text`, log_datetime) " +
                "VALUES (?, ?, ?, ?, ?, ?)",
            logId.toString(),
            equipmentId.toString(),
            responsiblePerson.toString(),
            operation,
            "Текст",
            Timestamp.valueOf(LocalDateTime.of(2024, 1, 1, 12, 0)),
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
