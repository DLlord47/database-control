package db

import db.exception.AccessDeniedException
import db.exception.DataIntegrityException
import db.exception.NotFoundException
import db.model.CreateEquipmentCommand
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

class LogServiceTest {
    private lateinit var db: DbModule
    private lateinit var admin: User
    private lateinit var otherUser: User
    private lateinit var logId: UUID

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
        admin = db.createUser(name = "Администратор", role = "Admin")
        otherUser = db.createUser(name = "Другой пользователь", role = "User")
        logId =
            db.equipmentService
                .create(
                    CreateEquipmentCommand(
                        equipment = "Монитор LG",
                        category = "Монитор",
                        guaranteeDate = LocalDate.of(2028, 1, 1),
                        price = BigDecimal("5700.00"),
                        location = "склад",
                        responsiblePerson = admin.id,
                        operation = "Приобретение",
                        text = "Исходный текст",
                        logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0),
                    ),
                ).logId
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `author updates operation and text with trimming`() {
        val updated = db.logService.update(logId, admin.id, "  Перемещение  ", "  Новый текст  ")

        assertEquals("Перемещение", updated.operation)
        assertEquals("Новый текст", updated.text)
        assertEquals(updated, db.logService.getById(logId))
        assertEquals(
            "Перемещение",
            db.logService
                .listByEquipment(updated.equipment)
                .single()
                .operation,
        )
    }

    @Test
    fun `non author cannot update a log entry`() {
        assertFailsWith<AccessDeniedException> {
            db.logService.update(logId, otherUser.id, "Подмена", "Чужой текст")
        }

        val log = db.logService.getById(logId)
        assertNotNull(log)
        assertEquals("Приобретение", log.operation)
        assertEquals("Исходный текст", log.text)
    }

    @Test
    fun `update of missing log entry fails`() {
        assertFailsWith<NotFoundException> {
            db.logService.update(UUID.randomUUID(), admin.id, "Операция", "Текст")
        }
    }

    @Test
    fun `blank operation violates check constraint and rolls back`() {
        assertFailsWith<DataIntegrityException> {
            db.logService.update(logId, admin.id, "   ", "Текст не должен сохраниться")
        }

        val log = db.logService.getById(logId)
        assertNotNull(log)
        assertEquals("Приобретение", log.operation)
        assertEquals("Исходный текст", log.text)
    }
}
