package ru.yarsu

import db.DbModule
import db.TestDatabase
import db.createUser
import db.model.EquipmentStatus
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CsvImportTest {
    @Test
    fun `imports sample CSV into an empty database and skips orphan logs`() {
        val db = TestDatabase.freshModule()
        try {
            val imported = CsvImporter.importIfEmpty(db, "data/users.csv", "data/equipment.csv", "data/log.csv")
            assertTrue(imported)

            assertEquals(11, db.userService.listSorted().size)
            assertEquals(26, db.equipmentService.listPage(1, 50).size)
            assertEquals(25, count(db, "SELECT COUNT(*) FROM log_entries"))

            val devUser = db.userService.findById(UUID.fromString("de42a00f-7f43-4d10-808d-bee47fdeef51"))
            assertNotNull(devUser)
            assertEquals("User", devUser.role)
            assertEquals("dlord4840+user@gmail.com", devUser.email)

            val equipment = db.equipmentService.getById(UUID.fromString("7368663e-25cd-4b67-9f28-1d6c596df645"))
            assertNotNull(equipment)
            assertEquals("Телефон", equipment.category)
            assertEquals("7200.00", equipment.price.toString())
            assertEquals(EquipmentStatus.ACTIVE, equipment.status)
            assertTrue(equipment.isUsed)
            assertEquals(UUID.fromString("de42a00f-7f43-4d10-808d-bee47fdeef51"), equipment.user)

            val registered = db.userService.findById(UUID.fromString("54d31c98-5a28-4038-9136-d263b82a513b"))
            assertNotNull(registered)
            assertEquals(
                OffsetDateTime.of(2023, 1, 1, 8, 0, 0, 0, ZoneOffset.UTC),
                registered.registrationDateTime,
            )

            // One of the four orphan log rows from the old CSV storage.
            assertNull(db.logService.getById(UUID.fromString("4825b7ae-3e9f-40d9-a7fa-cf4a3489d708")))

            // The database is no longer empty, so a repeated import is a no-op.
            assertFalse(CsvImporter.importIfEmpty(db, "data/users.csv", "data/equipment.csv", "data/log.csv"))
            assertEquals(11, db.userService.listSorted().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `does not touch a database that already has users`() {
        val db = TestDatabase.freshModule()
        try {
            db.createUser(name = "Существующий пользователь")
            assertFalse(CsvImporter.importIfEmpty(db, "data/users.csv", "data/equipment.csv", "data/log.csv"))
            assertEquals(1, db.userService.listSorted().size)
            assertEquals(0, count(db, "SELECT COUNT(*) FROM equipment"))
        } finally {
            db.close()
        }
    }

    private fun count(
        db: DbModule,
        sql: String,
    ): Int =
        db.database.read { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { resultSet ->
                    check(resultSet.next())
                    resultSet.getInt(1)
                }
            }
        }
}
