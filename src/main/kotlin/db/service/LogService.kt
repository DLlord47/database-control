package db.service

import db.Database
import db.exception.AccessDeniedException
import db.exception.NotFoundException
import db.model.LogEntry
import db.repository.LogRepository
import db.translateSql
import java.util.UUID

class LogService internal constructor(
    private val database: Database,
    private val logs: LogRepository,
) {
    fun getById(id: UUID): LogEntry? = logs.findById(id)

    fun listByEquipment(equipmentId: UUID): List<LogEntry> = logs.listByEquipment(equipmentId)

    fun update(
        logId: UUID,
        actorId: UUID,
        operation: String,
        text: String,
    ): LogEntry =
        translateSql {
            database.transaction { connection ->
                val current =
                    logs.findById(connection, logId, forUpdate = true)
                        ?: throw NotFoundException("LogEntry", logId)
                if (current.responsiblePerson != actorId) {
                    throw AccessDeniedException("Only the author of a log entry can edit it")
                }
                val updated = current.copy(operation = operation.trim(), text = text.trim())
                if (updated != current) {
                    logs.update(connection, updated)
                }
                updated
            }
        }
}
