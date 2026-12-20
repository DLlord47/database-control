package db.repository

import db.Database
import db.model.LogEntry
import java.sql.Connection
import java.util.UUID

class LogRepository internal constructor(
    private val database: Database,
) {
    fun findById(id: UUID): LogEntry? = database.read { connection -> findById(connection, id) }

    fun findById(
        connection: Connection,
        id: UUID,
        forUpdate: Boolean = false,
    ): LogEntry? {
        val sql =
            "SELECT $LOG_COLUMNS FROM log_entries WHERE id = ?" +
                if (forUpdate) " FOR UPDATE" else ""
        return connection.prepareStatement(sql).use { statement ->
            statement.setString(1, id.toString())
            statement.executeQuery().use { resultSet ->
                if (resultSet.next()) resultSet.toLogEntry() else null
            }
        }
    }

    fun listByEquipment(equipmentId: UUID): List<LogEntry> = database.read { connection -> listByEquipment(connection, equipmentId) }

    fun listByEquipment(
        connection: Connection,
        equipmentId: UUID,
    ): List<LogEntry> =
        connection
            .prepareStatement(
                "SELECT $LOG_COLUMNS FROM log_entries WHERE equipment_id = ? " +
                    "ORDER BY log_datetime DESC, id ASC",
            ).use { statement ->
                statement.setString(1, equipmentId.toString())
                statement.executeQuery().use { resultSet ->
                    buildList {
                        while (resultSet.next()) {
                            add(resultSet.toLogEntry())
                        }
                    }
                }
            }

    fun insert(
        connection: Connection,
        log: LogEntry,
    ) {
        connection
            .prepareStatement(
                "INSERT INTO log_entries (id, equipment_id, responsible_person, operation, `text`, log_datetime) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
            ).use { statement ->
                statement.setString(1, log.id.toString())
                statement.setString(2, log.equipment.toString())
                statement.setString(3, log.responsiblePerson.toString())
                statement.setString(4, log.operation)
                statement.setString(5, log.text)
                statement.setOffsetDateTime(6, log.logDateTime)
                statement.executeUpdate()
            }
    }

    fun update(
        connection: Connection,
        log: LogEntry,
    ) {
        connection
            .prepareStatement(
                "UPDATE log_entries SET operation = ?, `text` = ? WHERE id = ?",
            ).use { statement ->
                statement.setString(1, log.operation)
                statement.setString(2, log.text)
                statement.setString(3, log.id.toString())
                statement.executeUpdate()
            }
    }

    private companion object {
        const val LOG_COLUMNS = "id, equipment_id, responsible_person, operation, `text`, log_datetime"
    }
}
