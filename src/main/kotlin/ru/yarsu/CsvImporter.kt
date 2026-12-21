package ru.yarsu

import db.DbModule
import db.repository.toUtcMicros
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.ZoneOffset
import db.model.Equipment as DbEquipment
import db.model.LogEntry as DbLogEntry
import db.model.User as DbUser

/**
 * One-time migration of the legacy CSV data into an empty database.
 *
 * The CSV files are read only when the `users` table is empty; afterwards the
 * database is the only source of truth. Rows are imported in one transaction.
 * Log rows that reference missing equipment (orphans allowed by the old CSV
 * storage) are skipped because the database foreign key rejects them.
 */
object CsvImporter {
    fun importIfEmpty(
        db: DbModule,
        usersFile: String?,
        equipmentFile: String?,
        logFile: String?,
    ): Boolean {
        if (db.userService.listSorted().isNotEmpty()) {
            return false
        }
        if (usersFile == null) {
            return false
        }

        val userRows = readUserData(usersFile)
        val equipmentRows = equipmentFile?.let { readEquipmentData(it) } ?: emptyList()
        val logRows = logFile?.let { readLogData(it) } ?: emptyList()

        var importedLogs = 0
        var skippedLogs = 0
        db.database.transaction { connection ->
            userRows.forEach { db.users.insert(connection, it.toDbUser()) }
            equipmentRows.forEach { db.equipment.insert(connection, it.toDbEquipment()) }

            val equipmentIds = equipmentRows.map { it.id }.toSet()
            logRows.forEach { log ->
                if (log.equipment in equipmentIds) {
                    db.logs.insert(connection, log.toDbLog())
                    importedLogs++
                } else {
                    skippedLogs++
                }
            }
        }

        println(
            "Imported CSV data: ${userRows.size} users, ${equipmentRows.size} equipment, " +
                "$importedLogs log entries (skipped $skippedLogs orphan log entries).",
        )
        return true
    }

    private fun User.toDbUser(): DbUser =
        DbUser(
            id = id,
            name = name.trim(),
            registrationDateTime = registrationDateTime.atOffset(ZoneOffset.UTC).toUtcMicros(),
            email = email.trim().lowercase(),
            position = position.trim(),
            role = role,
        )

    private fun Equipment.toDbEquipment(): DbEquipment =
        DbEquipment(
            id = id,
            equipment = equipment,
            category = category,
            guaranteeDate = guaranteeDate,
            isUsed = user != null,
            price = BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP),
            location = location,
            responsiblePerson = responsiblePerson,
            user = user,
        )

    private fun LogEntry.toDbLog(): DbLogEntry =
        DbLogEntry(
            id = id,
            equipment = equipment,
            responsiblePerson = responsiblePerson,
            operation = operation,
            text = text,
            logDateTime = logDateTime.atOffset(ZoneOffset.UTC).toUtcMicros(),
        )
}
