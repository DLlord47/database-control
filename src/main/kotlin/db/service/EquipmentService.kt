package db.service

import db.Database
import db.exception.AlreadyWrittenOffException
import db.exception.NotFoundException
import db.mapSqlException
import db.model.CreateEquipmentCommand
import db.model.CreatedEquipmentResult
import db.model.Equipment
import db.model.EquipmentDetails
import db.model.EquipmentStatus
import db.model.LogEntry
import db.model.PatchEquipmentCommand
import db.model.PatchEquipmentResult
import db.model.WriteOffResult
import db.repository.EquipmentRepository
import db.repository.LogRepository
import db.repository.setLocalDate
import db.repository.setLocalDateTime
import db.repository.setUuid
import db.translateSql
import java.sql.SQLException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID

class EquipmentService internal constructor(
    private val database: Database,
    private val equipment: EquipmentRepository,
    private val logs: LogRepository,
) {
    fun create(command: CreateEquipmentCommand): CreatedEquipmentResult {
        val equipmentId = UUID.randomUUID()
        val logId = UUID.randomUUID()
        try {
            database.read { connection ->
                connection.prepareStatement(CREATE_EQUIPMENT_SQL).use { statement ->
                    statement.setString(1, equipmentId.toString())
                    statement.setString(2, command.equipment)
                    statement.setString(3, command.category)
                    statement.setLocalDate(4, command.guaranteeDate)
                    statement.setBigDecimal(5, command.price)
                    statement.setString(6, command.location)
                    statement.setString(7, command.responsiblePerson.toString())
                    statement.setUuid(8, command.user)
                    statement.setString(9, logId.toString())
                    statement.setString(10, command.operation)
                    statement.setString(11, command.text)
                    statement.setLocalDateTime(12, command.logDateTime.truncatedTo(ChronoUnit.MICROS))
                    statement.execute()
                }
            }
        } catch (error: SQLException) {
            throw mapSqlException(error)
        }
        return CreatedEquipmentResult(equipmentId, logId)
    }

    /**
     * Updates the equipment and appends a log entry in one transaction.
     * Returns `null` if the patch does not change any field.
     */
    fun patch(
        equipmentId: UUID,
        actorId: UUID,
        command: PatchEquipmentCommand,
    ): PatchEquipmentResult? =
        translateSql {
            database.transaction { connection ->
                val current =
                    equipment.findById(connection, equipmentId, forUpdate = true)
                        ?: throw NotFoundException("Equipment", equipmentId)
                if (current.status != EquipmentStatus.ACTIVE) {
                    throw AlreadyWrittenOffException(equipmentId)
                }

                val newUser =
                    when {
                        command.clearUser -> null
                        command.user != null -> command.user
                        else -> current.user
                    }
                val updated =
                    current.copy(
                        equipment = command.equipment ?: current.equipment,
                        category = command.category ?: current.category,
                        guaranteeDate = command.guaranteeDate ?: current.guaranteeDate,
                        price = command.price ?: current.price,
                        location = command.location ?: current.location,
                        responsiblePerson = command.responsiblePerson ?: current.responsiblePerson,
                        user = newUser,
                        isUsed = newUser != null,
                    )
                if (updated == current) {
                    return@transaction null
                }

                equipment.update(connection, updated)
                val log =
                    LogEntry(
                        id = UUID.randomUUID(),
                        equipment = equipmentId,
                        responsiblePerson = actorId,
                        operation = command.operation,
                        text = command.text,
                        logDateTime = command.logDateTime.truncatedTo(ChronoUnit.MICROS),
                    )
                logs.insert(connection, log)
                PatchEquipmentResult(log.id)
            }
        }

    /**
     * Writes the equipment off via a stored procedure. The procedure locks the
     * row, checks the current status and writes the log entry atomically.
     */
    fun writeOff(
        equipmentId: UUID,
        actorId: UUID,
        operation: String,
        text: String,
        logDateTime: LocalDateTime = LocalDateTime.now(),
    ): WriteOffResult {
        val logId = UUID.randomUUID()
        try {
            database.read { connection ->
                connection.prepareStatement(WRITE_OFF_SQL).use { statement ->
                    statement.setString(1, equipmentId.toString())
                    statement.setString(2, actorId.toString())
                    statement.setString(3, logId.toString())
                    statement.setString(4, operation)
                    statement.setString(5, text)
                    statement.setLocalDateTime(6, logDateTime.truncatedTo(ChronoUnit.MICROS))
                    statement.execute()
                }
            }
        } catch (error: SQLException) {
            val message = error.message.orEmpty()
            if (error.sqlState == "45000") {
                if (message.contains("EQUIPMENT_NOT_FOUND")) {
                    throw NotFoundException("Equipment", equipmentId, error)
                }
                if (message.contains("EQUIPMENT_ALREADY_WRITTEN_OFF")) {
                    throw AlreadyWrittenOffException(equipmentId, error)
                }
            }
            throw mapSqlException(error)
        }
        return WriteOffResult(logId)
    }

    fun getById(id: UUID): Equipment? = equipment.findById(id)

    fun getDetails(id: UUID): EquipmentDetails? =
        database.read { connection ->
            val found = equipment.findById(connection, id) ?: return@read null
            EquipmentDetails(found, logs.listByEquipment(connection, id))
        }

    fun listPage(
        page: Int,
        perPage: Int,
        onlyUnused: Boolean = false,
        categories: Set<String>? = null,
        guaranteeBefore: LocalDate? = null,
    ): List<Equipment> =
        equipment.listPage(
            page = page,
            perPage = perPage,
            onlyUnused = onlyUnused,
            categories = categories,
            guaranteeBefore = guaranteeBefore,
        )

    private companion object {
        const val CREATE_EQUIPMENT_SQL =
            "CALL sp_create_equipment_with_log(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"

        const val WRITE_OFF_SQL =
            "CALL sp_write_off_equipment(?, ?, ?, ?, ?, ?)"
    }
}
