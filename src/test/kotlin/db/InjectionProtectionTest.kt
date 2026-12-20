package db

import db.model.CreateEquipmentCommand
import db.model.PatchEquipmentCommand
import db.model.RegisterUserCommand
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InjectionProtectionTest {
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
    fun `malicious strings are stored as data and do not affect schema`() {
        val maliciousName = "Ноутбук'; DROP TABLE equipment; --"
        val maliciousLocation = "' OR '1'='1"
        val maliciousOperation = "Приобретение'; DROP TABLE log_entries; --"
        val maliciousText = "x'); DELETE FROM users; --"

        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = maliciousName,
                    category = "ПК",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("100.00"),
                    location = maliciousLocation,
                    responsiblePerson = admin.id,
                    operation = maliciousOperation,
                    text = maliciousText,
                ),
            )

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals(maliciousName, equipment.equipment)
        assertEquals(maliciousLocation, equipment.location)

        val log = db.logService.getById(created.logId)
        assertNotNull(log)
        assertEquals(maliciousOperation, log.operation)
        assertEquals(maliciousText, log.text)

        assertEquals(1, db.count("equipment"))
        assertEquals(1, db.count("log_entries"))
        assertEquals(1, db.count("users"))
        assertEquals(
            1,
            db.statisticsService
                .byCategory()
                .single()
                .count,
        )
    }

    @Test
    fun `category filter treats injection payload as a literal value`() {
        db.equipmentService.create(
            CreateEquipmentCommand(
                equipment = "Монитор LG",
                category = "Монитор",
                guaranteeDate = LocalDate.of(2028, 1, 1),
                price = BigDecimal("100.00"),
                location = "склад",
                responsiblePerson = admin.id,
                operation = "Приобретение",
            ),
        )

        val payloads =
            setOf(
                "Монитор' OR '1'='1",
                "Монитор'; DROP TABLE equipment; --",
                "' UNION SELECT * FROM users --",
            )
        for (payload in payloads) {
            assertTrue(
                db.equipmentService.listPage(1, 10, categories = setOf(payload)).isEmpty(),
                "Payload must not return rows: $payload",
            )
        }

        assertEquals(1, db.equipmentService.listPage(1, 10, categories = setOf("Монитор")).size)
        assertEquals(1, db.count("equipment"))
        assertEquals(1, db.count("users"))
    }

    @Test
    fun `malicious user fields and email lookup are safe`() {
        val maliciousName = "Роберт'); DROP TABLE users; --"
        val maliciousPosition = "Инженер'; DELETE FROM equipment; --"
        val user =
            db.userService.register(
                RegisterUserCommand(
                    name = maliciousName,
                    email = "o'hara@example.com",
                    position = maliciousPosition,
                    role = "User",
                ),
            )

        assertEquals(maliciousName, user.name)
        assertEquals(maliciousPosition, user.position)
        assertEquals("o'hara@example.com", user.email)
        assertEquals(user, db.userService.findByEmail("O'HARA@example.com"))
        assertNull(db.userService.findByEmail("' OR '1'='1"))
        assertEquals(2, db.count("users"))
        assertEquals(5, db.count("categories"))
        assertTrue(db.equipmentService.listPage(1, 10).isEmpty())
    }

    @Test
    fun `log update stores injection payload verbatim`() {
        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = "Монитор LG",
                    category = "Монитор",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("100.00"),
                    location = "склад",
                    responsiblePerson = admin.id,
                    operation = "Приобретение",
                ),
            )
        val maliciousOperation = "Операция'; DROP TABLE log_entries; --"
        val maliciousText = "Текст'); DELETE FROM equipment; --"

        db.logService.update(created.logId, admin.id, maliciousOperation, maliciousText)

        val log = db.logService.getById(created.logId)
        assertNotNull(log)
        assertEquals(maliciousOperation, log.operation)
        assertEquals(maliciousText, log.text)
        assertEquals(1, db.count("log_entries"))
        assertEquals(1, db.count("equipment"))
    }

    @Test
    fun `patch fields with injection payload are stored as data`() {
        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = "Монитор LG",
                    category = "Монитор",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("100.00"),
                    location = "склад",
                    responsiblePerson = admin.id,
                    operation = "Приобретение",
                ),
            )
        val payload = "офис'; UPDATE users SET role_name = 'Admin'; --"

        val patch =
            db.equipmentService.patch(
                created.equipmentId,
                admin.id,
                PatchEquipmentCommand(
                    location = payload,
                    operation = "Перемещение",
                    text = payload,
                    logDateTime = LocalDateTime.of(2024, 2, 1, 10, 0),
                ),
            )
        assertNotNull(patch)

        assertEquals(payload, db.equipmentService.getById(created.equipmentId)?.location)
        assertEquals(1, db.count("users"))
        assertEquals("Admin", db.userService.findById(admin.id)?.role)
        assertEquals(2, db.count("log_entries"))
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
