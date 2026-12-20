package db

import db.exception.AlreadyWrittenOffException
import db.exception.DuplicateEmailException
import db.model.CreateEquipmentCommand
import db.model.EquipmentStatus
import db.model.PatchEquipmentCommand
import db.model.RegisterUserCommand
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ConcurrencyTest {
    private lateinit var db: DbModule
    private lateinit var admin: User

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule(TestDatabase.config.copy(maxPoolSize = 20))
        admin = db.createUser(name = "Администратор", role = "Admin")
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `concurrent equipment creation stores all items and logs`() {
        val threads = 16
        val baseTime = LocalDateTime.of(2024, 1, 1, 9, 0)

        val results =
            runConcurrently(threads) { index ->
                db.equipmentService.create(
                    CreateEquipmentCommand(
                        equipment = "Ноутбук № $index",
                        category = "ПК",
                        guaranteeDate = LocalDate.of(2028, 1, 1),
                        price = BigDecimal("1000.00"),
                        location = "склад",
                        responsiblePerson = admin.id,
                        operation = "Приобретение",
                        text = "Поток $index",
                        logDateTime = baseTime.plusSeconds(index.toLong()),
                    ),
                )
            }

        val failures = results.mapNotNull { it.exceptionOrNull() }
        assertTrue(failures.isEmpty(), "Unexpected failures: $failures")
        val created = results.map { it.getOrThrow() }
        assertEquals(threads, created.map { it.equipmentId }.toSet().size)
        assertEquals(threads, created.map { it.logId }.toSet().size)
        assertEquals(threads, db.count("equipment"))
        assertEquals(threads, db.count("log_entries"))
    }

    @Test
    fun `concurrent write off of the same equipment succeeds only once`() {
        val threads = 8
        val created = db.createEquipment(admin.id)

        val results =
            runConcurrently(threads) { index ->
                db.equipmentService.writeOff(created.equipmentId, admin.id, "Списание", "Поток $index")
            }

        val successes = results.filter { it.isSuccess }
        val failures = results.mapNotNull { it.exceptionOrNull() }
        assertEquals(1, successes.size, "Failures: $failures")
        assertEquals(threads - 1, failures.filterIsInstance<AlreadyWrittenOffException>().size)
        assertTrue(failures.all { it is AlreadyWrittenOffException }, "Unexpected failures: $failures")

        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertEquals(EquipmentStatus.WRITTEN_OFF, equipment.status)
        assertEquals(2, db.count("log_entries"))
        assertEquals(1, db.logService.listByEquipment(created.equipmentId).count { it.operation == "Списание" })
    }

    @Test
    fun `concurrent patches are serialized by row lock and all changes are logged`() {
        val threads = 8
        val created = db.createEquipment(admin.id)
        val baseTime = LocalDateTime.of(2024, 2, 1, 10, 0)

        val results =
            runConcurrently(threads) { index ->
                db.equipmentService.patch(
                    equipmentId = created.equipmentId,
                    actorId = admin.id,
                    command =
                        PatchEquipmentCommand(
                            location = "Локация-$index",
                            operation = "Перемещение",
                            text = "Поток $index",
                            logDateTime = baseTime.plusSeconds(index.toLong()),
                        ),
                )
            }

        val failures = results.mapNotNull { it.exceptionOrNull() }
        assertTrue(failures.isEmpty(), "Unexpected failures: $failures")
        val patchResults = results.mapNotNull { it.getOrNull() }
        assertEquals(threads, patchResults.size)
        assertEquals(threads, patchResults.map { it.logId }.toSet().size)

        val expectedLocations = (0 until threads).map { "Локация-$it" }.toSet()
        val equipment = db.equipmentService.getById(created.equipmentId)
        assertNotNull(equipment)
        assertTrue(equipment.location in expectedLocations, "Unexpected location: ${equipment.location}")
        assertEquals(EquipmentStatus.ACTIVE, equipment.status)
        assertEquals(threads + 1, db.count("log_entries"))
        assertEquals(threads + 1, db.logService.listByEquipment(created.equipmentId).size)
    }

    @Test
    fun `concurrent registration with the same email creates exactly one user`() {
        val threads = 8

        val results =
            runConcurrently(threads) { index ->
                db.userService.register(
                    RegisterUserCommand(
                        name = "Пользователь $index",
                        email = if (index % 2 == 0) "race@example.com" else "RACE@Example.com",
                        position = "Инженер",
                        role = "User",
                    ),
                )
            }

        val successes = results.filter { it.isSuccess }
        val failures = results.mapNotNull { it.exceptionOrNull() }
        assertEquals(1, successes.size, "Failures: $failures")
        assertEquals(threads - 1, failures.filterIsInstance<DuplicateEmailException>().size)
        assertTrue(failures.all { it is DuplicateEmailException }, "Unexpected failures: $failures")
        assertEquals(2, db.count("users"))
        assertNotNull(db.userService.findByEmail("race@example.com"))
    }

    private fun DbModule.createEquipment(responsiblePerson: java.util.UUID): db.model.CreatedEquipmentResult =
        equipmentService.create(
            CreateEquipmentCommand(
                equipment = "Монитор LG",
                category = "Монитор",
                guaranteeDate = LocalDate.of(2028, 1, 1),
                price = BigDecimal("5700.00"),
                location = "склад",
                responsiblePerson = responsiblePerson,
                operation = "Приобретение",
                logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0),
            ),
        )

    private fun <T> runConcurrently(
        threads: Int,
        task: (Int) -> T,
    ): List<Result<T>> {
        val executor = Executors.newFixedThreadPool(threads)
        val startGate = CountDownLatch(1)
        val futures =
            (0 until threads).map { index ->
                executor.submit<Result<T>> {
                    startGate.await()
                    runCatching { task(index) }
                }
            }
        startGate.countDown()
        return try {
            futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
            executor.awaitTermination(5, TimeUnit.SECONDS)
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
