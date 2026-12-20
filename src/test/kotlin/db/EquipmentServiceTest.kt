package db

import db.exception.AlreadyWrittenOffException
import db.exception.DataIntegrityException
import db.exception.NotFoundException
import db.model.CreateEquipmentCommand
import db.model.CreatedEquipmentResult
import db.model.Equipment
import db.model.EquipmentStatus
import db.model.PatchEquipmentCommand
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EquipmentServiceTest {
    private lateinit var db: DbModule
    private lateinit var admin: User
    private lateinit var user1: User
    private lateinit var user2: User

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
        admin = db.createUser(name = "Администратор", role = "Admin")
        user1 = db.createUser(name = "Анна", role = "User")
        user2 = db.createUser(name = "Борис", role = "User")
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `create stores equipment and log entry atomically`() {
        val createdAt = LocalDateTime.of(2024, 1, 1, 9, 0, 0, 123_456_000)
        val result =
            db.createEquipment(
                name = "Монитор LG 20M47D",
                price = "5700.00",
                location = "офис, кабинет № 15",
                user = user1.id,
                logDateTime = createdAt,
            )

        val equipment = db.equipmentService.getById(result.equipmentId)
        assertNotNull(equipment)
        assertEquals("Монитор LG 20M47D", equipment.equipment)
        assertEquals("Монитор", equipment.category)
        assertEquals(LocalDate.of(2028, 1, 1), equipment.guaranteeDate)
        assertEquals(BigDecimal("5700.00"), equipment.price)
        assertEquals("офис, кабинет № 15", equipment.location)
        assertEquals(admin.id, equipment.responsiblePerson)
        assertEquals(user1.id, equipment.user)
        assertTrue(equipment.isUsed)
        assertEquals(EquipmentStatus.ACTIVE, equipment.status)
        assertNull(equipment.writtenOffAt)

        val log = db.logService.getById(result.logId)
        assertNotNull(log)
        assertEquals(result.equipmentId, log.equipment)
        assertEquals(admin.id, log.responsiblePerson)
        assertEquals("Приобретение", log.operation)
        assertEquals("Приобретение нового оборудования", log.text)
        assertEquals(createdAt, log.logDateTime)

        val details = db.equipmentService.getDetails(result.equipmentId)
        assertNotNull(details)
        assertEquals(listOf(result.logId), details.logs.map { it.id })
        assertEquals(1, db.count("equipment"))
        assertEquals(1, db.count("log_entries"))
    }

    @Test
    fun `create without user marks equipment as unused`() {
        val result = db.createEquipment(user = null)

        val equipment = db.equipmentService.getById(result.equipmentId)
        assertNotNull(equipment)
        assertNull(equipment.user)
        assertFalse(equipment.isUsed)
        assertTrue(db.equipmentService.listPage(1, 10, onlyUnused = true).any { it.id == result.equipmentId })
    }

    @Test
    fun `stored procedure rolls back equipment when log insert fails`() {
        val error =
            assertFailsWith<DataIntegrityException> {
                db.createEquipment(operation = "   ")
            }
        assertTrue(error.message.orEmpty().isNotBlank())
        assertEquals(0, db.count("equipment"))
        assertEquals(0, db.count("log_entries"))
    }

    @Test
    fun `create rejects invalid references and negative price`() {
        assertFailsWith<DataIntegrityException> {
            db.createEquipment(user = UUID.randomUUID())
        }
        assertFailsWith<DataIntegrityException> {
            db.createEquipment(category = "Космолет")
        }
        assertFailsWith<DataIntegrityException> {
            db.createEquipment(price = "-1.00")
        }
        assertFailsWith<DataIntegrityException> {
            db.createEquipment(responsiblePerson = UUID.randomUUID())
        }
        assertEquals(0, db.count("equipment"))
        assertEquals(0, db.count("log_entries"))
    }

    @Test
    fun `patch updates fields and appends a log entry`() {
        val created = db.createEquipment(user = user1.id, logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0))
        val patchedAt = LocalDateTime.of(2024, 2, 1, 10, 30)

        val patchResult =
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command =
                    PatchEquipmentCommand(
                        equipment = "Монитор Acer K202HQL",
                        category = "ПК",
                        guaranteeDate = LocalDate.of(2029, 5, 20),
                        price = BigDecimal("6000.50"),
                        location = "офис, кабинет № 26",
                        responsiblePerson = user1.id,
                        user = user2.id,
                        operation = "Перемещение",
                        text = "Передано другому сотруднику",
                        logDateTime = patchedAt,
                    ),
            )
        assertNotNull(patchResult)

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals("Монитор Acer K202HQL", equipment.equipment)
        assertEquals("ПК", equipment.category)
        assertEquals(LocalDate.of(2029, 5, 20), equipment.guaranteeDate)
        assertEquals(BigDecimal("6000.50"), equipment.price)
        assertEquals("офис, кабинет № 26", equipment.location)
        assertEquals(user1.id, equipment.responsiblePerson)
        assertEquals(user2.id, equipment.user)
        assertTrue(equipment.isUsed)

        val details = db.equipmentService.getDetails(created.equipmentId)
        assertNotNull(details)
        assertEquals(2, details.logs.size)
        assertEquals(patchResult.logId, details.logs.first().id)
        assertEquals("Перемещение", details.logs.first().operation)
        assertEquals("Передано другому сотруднику", details.logs.first().text)
        assertEquals(patchedAt, details.logs.first().logDateTime)
        assertEquals(admin.id, details.logs.first().responsiblePerson)
    }

    @Test
    fun `patch can clear the user and returns null when nothing changed`() {
        val created = db.createEquipment(user = user1.id, logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0))

        val unchanged =
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command = PatchEquipmentCommand(operation = "Без изменений", text = ""),
            )
        assertNull(unchanged)
        assertEquals(1, db.count("log_entries"))

        val cleared =
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command =
                    PatchEquipmentCommand(
                        clearUser = true,
                        operation = "Возврат на склад",
                        text = "Пользователь больше не закреплён",
                        logDateTime = LocalDateTime.of(2024, 2, 1, 10, 0),
                    ),
            )
        assertNotNull(cleared)

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertNull(equipment.user)
        assertFalse(equipment.isUsed)
        assertEquals(2, db.count("log_entries"))
    }

    @Test
    fun `patch rolls back both update and log when constraint fails`() {
        val created = db.createEquipment(user = user1.id)

        assertFailsWith<DataIntegrityException> {
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command =
                    PatchEquipmentCommand(
                        category = "Космолет",
                        location = "новое место",
                        operation = "Редактирование",
                        text = "Некорректная категория",
                    ),
            )
        }

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals("Монитор", equipment.category)
        assertEquals("склад", equipment.location)
        assertEquals(1, db.count("log_entries"))
    }

    @Test
    fun `patch rejects missing and written off equipment`() {
        val missingId = UUID.randomUUID()
        assertFailsWith<NotFoundException> {
            db.equipmentService.patch(
                equipmentId = missingId,
                actorId = admin.id,
                command = PatchEquipmentCommand(location = "склад", operation = "Редактирование", text = ""),
            )
        }

        val created = db.createEquipment()
        db.equipmentService.writeOff(created.equipmentId, admin.id, "Списание", "")
        assertFailsWith<AlreadyWrittenOffException> {
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command = PatchEquipmentCommand(location = "склад", operation = "Редактирование", text = ""),
            )
        }
    }

    @Test
    fun `write off marks equipment and appends log entry`() {
        val created = db.createEquipment(user = user1.id, logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0))
        val writeOffTime = LocalDateTime.of(2024, 6, 15, 18, 45, 30, 654_321_000)

        val result =
            db.equipmentService.writeOff(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                operation = "Списание: Монитор LG 20M47D",
                text = "",
                logDateTime = writeOffTime,
            )

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals(EquipmentStatus.WRITTEN_OFF, equipment.status)
        assertEquals(writeOffTime, equipment.writtenOffAt)
        assertEquals(user1.id, equipment.user)
        assertTrue(equipment.isUsed)

        val log = db.logService.getById(result.logId)
        assertNotNull(log)
        assertEquals("Списание: Монитор LG 20M47D", log.operation)
        assertEquals("", log.text)
        assertEquals(writeOffTime, log.logDateTime)
        assertEquals(admin.id, log.responsiblePerson)

        assertTrue(db.equipmentService.listPage(1, 10).isEmpty())
        assertNotNull(db.equipmentService.getById(created.equipmentId))
        assertEquals(2, db.count("log_entries"))
    }

    @Test
    fun `repeated write off is rejected and creates no extra log`() {
        val created = db.createEquipment()

        db.equipmentService.writeOff(created.equipmentId, admin.id, "Списание", "")
        assertFailsWith<AlreadyWrittenOffException> {
            db.equipmentService.writeOff(created.equipmentId, admin.id, "Списание повторно", "")
        }

        assertEquals(2, db.count("log_entries"))
    }

    @Test
    fun `write off of missing equipment fails`() {
        val missingId = UUID.randomUUID()
        assertFailsWith<NotFoundException> {
            db.equipmentService.writeOff(missingId, admin.id, "Списание", "")
        }
        assertEquals(0, db.count("log_entries"))
    }

    @Test
    fun `write off procedure rolls back when log insert fails`() {
        val created = db.createEquipment()

        assertFailsWith<DataIntegrityException> {
            db.equipmentService.writeOff(created.equipmentId, admin.id, "   ", "")
        }

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals(EquipmentStatus.ACTIVE, equipment.status)
        assertNull(equipment.writtenOffAt)
        assertEquals(1, db.count("log_entries"))
    }

    @Test
    fun `listPage supports sorting, paging, filters and excludes written off equipment`() {
        val other =
            db.createEquipment(
                name = "Кабель HDMI",
                category = "Другое",
                guaranteeDate = LocalDate.of(2025, 1, 1),
                location = "склад",
                user = null,
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0),
            )
        val monitorUsed =
            db.createEquipment(
                name = "Монитор LG",
                category = "Монитор",
                guaranteeDate = LocalDate.of(2028, 1, 1),
                location = "офис",
                user = user1.id,
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 1),
            )
        val monitorUnused =
            db.createEquipment(
                name = "Монитор Acer",
                category = "Монитор",
                guaranteeDate = LocalDate.of(2029, 1, 1),
                location = "склад",
                responsiblePerson = user1.id,
                user = null,
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 2),
            )
        val pcUsed =
            db.createEquipment(
                name = "Системный блок",
                category = "ПК",
                guaranteeDate = LocalDate.of(2027, 6, 1),
                location = "офис",
                user = user2.id,
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 3),
            )
        val printerWrittenOff =
            db.createEquipment(
                name = "Принтер Canon",
                category = "Принтер",
                guaranteeDate = LocalDate.of(2026, 1, 1),
                location = "склад",
                user = null,
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 4),
            )
        db.equipmentService.writeOff(
            printerWrittenOff.equipmentId,
            admin.id,
            "Списание",
            "",
            LocalDateTime.of(2024, 1, 2, 9, 0),
        )

        val allActive = db.equipmentService.listPage(1, 10)
        assertEquals(4, allActive.size)
        assertEquals(
            listOf(other.equipmentId, monitorUsed.equipmentId, monitorUnused.equipmentId, pcUsed.equipmentId)
                .map { id -> allActive.first { it.id == id } }
                .sortedWith(compareBy<Equipment>({ it.category }, { it.id.toString() }))
                .map { it.id },
            allActive.map { it.id },
        )
        assertFalse(allActive.any { it.id == printerWrittenOff.equipmentId })

        val page1 = db.equipmentService.listPage(1, 2)
        val page2 = db.equipmentService.listPage(2, 2)
        assertEquals(allActive.take(2), page1)
        assertEquals(allActive.drop(2), page2)
        assertTrue(db.equipmentService.listPage(3, 2).isEmpty())

        val unused = db.equipmentService.listPage(1, 10, onlyUnused = true)
        assertEquals(setOf(other.equipmentId, monitorUnused.equipmentId), unused.map { it.id }.toSet())

        val monitorsAndPc = db.equipmentService.listPage(1, 10, categories = setOf("Монитор", "ПК"))
        assertEquals(
            setOf(monitorUsed.equipmentId, monitorUnused.equipmentId, pcUsed.equipmentId),
            monitorsAndPc.map { it.id }.toSet(),
        )

        val unusedMonitors =
            db.equipmentService.listPage(
                page = 1,
                perPage = 10,
                onlyUnused = true,
                categories = setOf("Монитор"),
            )
        assertEquals(listOf(monitorUnused.equipmentId), unusedMonitors.map { it.id })

        val expiring = db.equipmentService.listPage(1, 10, guaranteeBefore = LocalDate.of(2027, 6, 1))
        assertEquals(setOf(other.equipmentId, pcUsed.equipmentId), expiring.map { it.id }.toSet())

        assertFailsWith<IllegalArgumentException> { db.equipmentService.listPage(0, 10) }
        assertFailsWith<IllegalArgumentException> { db.equipmentService.listPage(1, 0) }
    }

    @Test
    fun `details return logs ordered from newest to oldest`() {
        val created = db.createEquipment(logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0))
        val firstPatch =
            db.equipmentService.patch(
                created.equipmentId,
                admin.id,
                PatchEquipmentCommand(
                    location = "офис",
                    operation = "Перемещение",
                    text = "Первый",
                    logDateTime = LocalDateTime.of(2024, 1, 2, 9, 0),
                ),
            )
        assertNotNull(firstPatch)
        val secondPatch =
            db.equipmentService.patch(
                created.equipmentId,
                admin.id,
                PatchEquipmentCommand(
                    location = "дом",
                    operation = "Перемещение",
                    text = "Второй",
                    logDateTime = LocalDateTime.of(2024, 1, 3, 9, 0),
                ),
            )
        assertNotNull(secondPatch)
        val writeOff =
            db.equipmentService.writeOff(
                created.equipmentId,
                admin.id,
                "Списание",
                "",
                LocalDateTime.of(2024, 1, 4, 9, 0),
            )

        val details = db.equipmentService.getDetails(created.equipmentId)
        assertNotNull(details)
        assertEquals(
            listOf(writeOff.logId, secondPatch.logId, firstPatch.logId, created.logId),
            details.logs.map { it.id },
        )
    }

    private fun DbModule.createEquipment(
        name: String = "Монитор LG 20M47D",
        category: String = "Монитор",
        guaranteeDate: LocalDate = LocalDate.of(2028, 1, 1),
        price: String = "5700.00",
        location: String = "склад",
        responsiblePerson: UUID = admin.id,
        user: UUID? = null,
        operation: String = "Приобретение",
        text: String = "Приобретение нового оборудования",
        logDateTime: LocalDateTime = LocalDateTime.of(2024, 1, 1, 9, 0),
    ): CreatedEquipmentResult =
        equipmentService.create(
            CreateEquipmentCommand(
                equipment = name,
                category = category,
                guaranteeDate = guaranteeDate,
                price = BigDecimal(price),
                location = location,
                responsiblePerson = responsiblePerson,
                user = user,
                operation = operation,
                text = text,
                logDateTime = logDateTime,
            ),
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
