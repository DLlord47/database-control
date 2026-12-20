package db.model

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

enum class EquipmentStatus {
    ACTIVE,
    WRITTEN_OFF,
}

data class User(
    val id: UUID,
    val name: String,
    val registrationDateTime: LocalDateTime,
    val email: String,
    val position: String,
    val role: String,
)

data class Equipment(
    val id: UUID,
    val equipment: String,
    val category: String,
    val guaranteeDate: LocalDate,
    val isUsed: Boolean,
    val price: BigDecimal,
    val location: String,
    val responsiblePerson: UUID,
    val user: UUID? = null,
    val status: EquipmentStatus = EquipmentStatus.ACTIVE,
    val writtenOffAt: LocalDateTime? = null,
)

data class LogEntry(
    val id: UUID,
    val equipment: UUID,
    val responsiblePerson: UUID,
    val operation: String,
    val text: String,
    val logDateTime: LocalDateTime,
)

data class EquipmentDetails(
    val equipment: Equipment,
    val logs: List<LogEntry>,
)

data class RegisterUserCommand(
    val name: String,
    val email: String,
    val position: String,
    val role: String,
    val registrationDateTime: LocalDateTime = LocalDateTime.now(),
)

data class CreateEquipmentCommand(
    val equipment: String,
    val category: String,
    val guaranteeDate: LocalDate,
    val price: BigDecimal,
    val location: String,
    val responsiblePerson: UUID,
    val user: UUID? = null,
    val operation: String,
    val text: String = "",
    val logDateTime: LocalDateTime = LocalDateTime.now(),
)

data class CreatedEquipmentResult(
    val equipmentId: UUID,
    val logId: UUID,
)

data class PatchEquipmentCommand(
    val equipment: String? = null,
    val category: String? = null,
    val guaranteeDate: LocalDate? = null,
    val price: BigDecimal? = null,
    val location: String? = null,
    val responsiblePerson: UUID? = null,
    val user: UUID? = null,
    val clearUser: Boolean = false,
    val operation: String,
    val text: String = "",
    val logDateTime: LocalDateTime = LocalDateTime.now(),
)

data class PatchEquipmentResult(
    val logId: UUID,
)

data class WriteOffResult(
    val logId: UUID,
)

data class CategoryStatistic(
    val category: String,
    val count: Int,
    val totalPrice: BigDecimal,
    val usersCount: Int,
)

data class PersonStatistic(
    val responsiblePerson: UUID,
    val responsiblePersonName: String,
    val count: Int,
    val totalPrice: BigDecimal,
    val usersCount: Int,
)

enum class StatisticsMode {
    CATEGORY,
    PERSON,
}
