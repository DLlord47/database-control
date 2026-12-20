package db

import db.model.CategoryStatistic
import db.model.CreateEquipmentCommand
import db.model.PersonStatistic
import db.model.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoredProceduresTest {
    private lateinit var db: DbModule
    private lateinit var admin: User
    private lateinit var anna: User
    private lateinit var boris: User

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
        admin = db.createUser(name = "Администратор", role = "Admin")
        anna = db.createUser(name = "Анна", role = "User")
        boris = db.createUser(name = "Борис", role = "User")
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `statistics by category are aggregated on the server and exclude written off equipment`() {
        create("Монитор", "100.00", admin, anna)
        create("Монитор", "50.00", admin, null)
        create("Монитор", "20.00", admin, boris)
        create("ПК", "200.50", anna, boris)
        val writtenOff = create("ПК", "300.00", admin, boris)
        db.equipmentService.writeOff(writtenOff, admin.id, "Списание", "")
        create("Принтер", "10.00", boris, anna)

        val statistics = db.statisticsService.byCategory()

        assertEquals(listOf("Монитор", "ПК", "Принтер"), statistics.map { it.category })
        assertStatistic(statistics[0], count = 3, totalPrice = "170.00", usersCount = 2)
        assertStatistic(statistics[1], count = 1, totalPrice = "200.50", usersCount = 1)
        assertStatistic(statistics[2], count = 1, totalPrice = "10.00", usersCount = 1)
    }

    @Test
    fun `statistics by responsible person include name and distinct users`() {
        create("Монитор", "100.00", admin, anna)
        create("Монитор", "50.00", admin, null)
        create("Монитор", "20.00", admin, boris)
        create("ПК", "200.50", anna, boris)
        val writtenOff = create("ПК", "300.00", admin, boris)
        db.equipmentService.writeOff(writtenOff, admin.id, "Списание", "")
        create("Принтер", "10.00", boris, anna)

        val statistics = db.statisticsService.byPerson()

        assertEquals(listOf("Администратор", "Анна", "Борис"), statistics.map { it.responsiblePersonName })
        assertEquals(listOf(admin.id, anna.id, boris.id), statistics.map { it.responsiblePerson })
        assertPersonStatistic(statistics[0], count = 3, totalPrice = "170.00", usersCount = 2)
        assertPersonStatistic(statistics[1], count = 1, totalPrice = "200.50", usersCount = 1)
        assertPersonStatistic(statistics[2], count = 1, totalPrice = "10.00", usersCount = 1)
    }

    @Test
    fun `statistics become empty when all equipment is written off`() {
        val first = create("Монитор", "100.00", admin, anna)
        val second = create("ПК", "200.00", anna, null)
        db.equipmentService.writeOff(first, admin.id, "Списание", "")
        db.equipmentService.writeOff(second, admin.id, "Списание", "")

        assertTrue(db.statisticsService.byCategory().isEmpty())
        assertTrue(db.statisticsService.byPerson().isEmpty())
    }

    private var counter = 0

    private fun create(
        category: String,
        price: String,
        responsiblePerson: User,
        user: User?,
    ): UUID {
        counter++
        return db.equipmentService
            .create(
                CreateEquipmentCommand(
                    equipment = "Оборудование № $counter",
                    category = category,
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal(price),
                    location = "склад",
                    responsiblePerson = responsiblePerson.id,
                    user = user?.id,
                    operation = "Приобретение",
                    text = "Тестовая запись",
                    logDateTime = LocalDateTime.of(2024, 1, 1, 9, 0).plusSeconds(counter.toLong()),
                ),
            ).equipmentId
    }

    private fun assertStatistic(
        statistic: CategoryStatistic,
        count: Int,
        totalPrice: String,
        usersCount: Int,
    ) {
        assertEquals(count, statistic.count)
        assertEquals(0, statistic.totalPrice.compareTo(BigDecimal(totalPrice)), "totalPrice=${statistic.totalPrice}")
        assertEquals(usersCount, statistic.usersCount)
    }

    private fun assertPersonStatistic(
        statistic: PersonStatistic,
        count: Int,
        totalPrice: String,
        usersCount: Int,
    ) {
        assertEquals(count, statistic.count)
        assertEquals(0, statistic.totalPrice.compareTo(BigDecimal(totalPrice)), "totalPrice=${statistic.totalPrice}")
        assertEquals(usersCount, statistic.usersCount)
    }
}
