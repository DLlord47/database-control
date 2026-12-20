package db.repository

import db.model.Equipment
import db.model.EquipmentStatus
import db.model.LogEntry
import db.model.User
import java.math.BigDecimal
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Timestamp
import java.sql.Types
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

private fun utcCalendar(): Calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))

/**
 * Normalizes an instant to UTC with microsecond precision, matching
 * TIMESTAMP(6) columns.
 */
internal fun OffsetDateTime.toUtcMicros(): OffsetDateTime = withOffsetSameInstant(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

internal fun ResultSet.uuid(column: String): UUID = UUID.fromString(getString(column))

internal fun ResultSet.uuidOrNull(column: String): UUID? = getString(column)?.let(UUID::fromString)

internal fun ResultSet.localDate(column: String): LocalDate = getDate(column).toLocalDate()

internal fun ResultSet.offsetDateTime(column: String): OffsetDateTime =
    getTimestamp(column, utcCalendar()).toInstant().atOffset(ZoneOffset.UTC)

internal fun ResultSet.offsetDateTimeOrNull(column: String): OffsetDateTime? =
    getTimestamp(column, utcCalendar())?.toInstant()?.atOffset(ZoneOffset.UTC)

internal fun ResultSet.toUser(): User =
    User(
        id = uuid("id"),
        name = getString("name"),
        registrationDateTime = offsetDateTime("registration_datetime"),
        email = getString("email"),
        position = getString("position"),
        role = getString("role_name"),
    )

internal fun ResultSet.toEquipment(): Equipment {
    val status = EquipmentStatus.valueOf(getString("status"))
    return Equipment(
        id = uuid("id"),
        equipment = getString("equipment"),
        category = getString("category"),
        guaranteeDate = localDate("guarantee_date"),
        isUsed = getBoolean("is_used"),
        price = getBigDecimal("price"),
        location = getString("location"),
        responsiblePerson = uuid("responsible_person"),
        user = uuidOrNull("user_id"),
        status = status,
        writtenOffAt = offsetDateTimeOrNull("written_off_at"),
    )
}

internal fun ResultSet.toLogEntry(): LogEntry =
    LogEntry(
        id = uuid("id"),
        equipment = uuid("equipment_id"),
        responsiblePerson = uuid("responsible_person"),
        operation = getString("operation"),
        text = getString("text"),
        logDateTime = offsetDateTime("log_datetime"),
    )

internal fun PreparedStatement.setUuid(
    index: Int,
    value: UUID?,
) {
    if (value == null) {
        setNull(index, Types.CHAR)
    } else {
        setString(index, value.toString())
    }
}

internal fun PreparedStatement.setLocalDate(
    index: Int,
    value: LocalDate?,
) {
    if (value == null) {
        setNull(index, Types.DATE)
    } else {
        setObject(index, value)
    }
}

internal fun PreparedStatement.setOffsetDateTime(
    index: Int,
    value: OffsetDateTime?,
) {
    if (value == null) {
        setNull(index, Types.TIMESTAMP)
    } else {
        setTimestamp(index, Timestamp.from(value.toInstant()), utcCalendar())
    }
}

internal fun PreparedStatement.setBigDecimalOrNull(
    index: Int,
    value: BigDecimal?,
) {
    if (value == null) {
        setNull(index, Types.DECIMAL)
    } else {
        setBigDecimal(index, value)
    }
}
