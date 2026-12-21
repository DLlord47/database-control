package db.repository

import db.Database
import db.model.Equipment
import java.sql.Connection
import java.time.LocalDate
import java.util.UUID

class EquipmentRepository internal constructor(
    private val database: Database,
) {
    fun findById(id: UUID): Equipment? = database.read { connection -> findById(connection, id) }

    fun findById(
        connection: Connection,
        id: UUID,
        forUpdate: Boolean = false,
    ): Equipment? {
        val sql =
            "SELECT $EQUIPMENT_COLUMNS FROM equipment WHERE id = ?" +
                if (forUpdate) " FOR UPDATE" else ""
        return connection.prepareStatement(sql).use { statement ->
            statement.setString(1, id.toString())
            statement.executeQuery().use { resultSet ->
                if (resultSet.next()) resultSet.toEquipment() else null
            }
        }
    }

    fun listPage(
        page: Int,
        perPage: Int,
        onlyUnused: Boolean = false,
        categories: Set<String>? = null,
        guaranteeBefore: LocalDate? = null,
    ): List<Equipment> {
        require(page >= 1) { "page must be >= 1" }
        require(perPage >= 1) { "perPage must be >= 1" }
        val offset = (page - 1).toLong() * perPage
        if (offset > Int.MAX_VALUE) {
            return emptyList()
        }
        return database.read { connection ->
            listPage(connection, offset.toInt(), perPage, onlyUnused, categories, guaranteeBefore)
        }
    }

    fun listPage(
        connection: Connection,
        offset: Int,
        limit: Int,
        onlyUnused: Boolean = false,
        categories: Set<String>? = null,
        guaranteeBefore: LocalDate? = null,
    ): List<Equipment> {
        require(offset >= 0) { "offset must be >= 0" }
        require(limit >= 1) { "limit must be >= 1" }

        val conditions = mutableListOf("status = 'ACTIVE'")
        val parameters = mutableListOf<Any>()
        if (onlyUnused) {
            conditions += "is_used = 0"
        }
        if (!categories.isNullOrEmpty()) {
            val sortedCategories = categories.sorted()
            conditions += "category IN (" + sortedCategories.joinToString(", ") { "?" } + ")"
            parameters.addAll(sortedCategories)
        }
        if (guaranteeBefore != null) {
            conditions += "guarantee_date <= ?"
            parameters.add(guaranteeBefore)
        }

        val sql =
            "SELECT $EQUIPMENT_COLUMNS FROM equipment " +
                "WHERE ${conditions.joinToString(" AND ")} " +
                "ORDER BY category ASC, id ASC LIMIT ? OFFSET ?"
        return connection.prepareStatement(sql).use { statement ->
            var index = 1
            for (parameter in parameters) {
                when (parameter) {
                    is String -> statement.setString(index++, parameter)
                    is LocalDate -> statement.setLocalDate(index++, parameter)
                    else -> error("Unsupported query parameter: $parameter")
                }
            }
            statement.setInt(index++, limit)
            statement.setInt(index, offset)
            statement.executeQuery().use { resultSet ->
                buildList {
                    while (resultSet.next()) {
                        add(resultSet.toEquipment())
                    }
                }
            }
        }
    }

    fun insert(
        connection: Connection,
        equipment: Equipment,
    ) {
        connection
            .prepareStatement(
                "INSERT INTO equipment (id, equipment, category, guarantee_date, price, location, " +
                    "responsible_person, user_id, is_used, status, written_off_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            ).use { statement ->
                statement.setString(1, equipment.id.toString())
                statement.setString(2, equipment.equipment)
                statement.setString(3, equipment.category)
                statement.setLocalDate(4, equipment.guaranteeDate)
                statement.setBigDecimal(5, equipment.price)
                statement.setString(6, equipment.location)
                statement.setString(7, equipment.responsiblePerson.toString())
                statement.setUuid(8, equipment.user)
                statement.setBoolean(9, equipment.isUsed)
                statement.setString(10, equipment.status.name)
                statement.setOffsetDateTime(11, equipment.writtenOffAt)
                statement.executeUpdate()
            }
    }

    fun update(
        connection: Connection,
        equipment: Equipment,
    ) {
        connection
            .prepareStatement(
                "UPDATE equipment SET equipment = ?, category = ?, guarantee_date = ?, price = ?, " +
                    "location = ?, responsible_person = ?, user_id = ?, is_used = ? WHERE id = ?",
            ).use { statement ->
                statement.setString(1, equipment.equipment)
                statement.setString(2, equipment.category)
                statement.setLocalDate(3, equipment.guaranteeDate)
                statement.setBigDecimal(4, equipment.price)
                statement.setString(5, equipment.location)
                statement.setString(6, equipment.responsiblePerson.toString())
                statement.setUuid(7, equipment.user)
                statement.setBoolean(8, equipment.isUsed)
                statement.setString(9, equipment.id.toString())
                statement.executeUpdate()
            }
    }

    private companion object {
        const val EQUIPMENT_COLUMNS =
            "id, equipment, category, guarantee_date, is_used, price, location, " +
                "responsible_person, user_id, status, written_off_at"
    }
}
