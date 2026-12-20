package ru.yarsu

import com.fasterxml.jackson.annotation.JsonProperty
import org.http4k.core.Body
import org.http4k.format.auto
import org.http4k.lens.BiDiLens
import org.http4k.lens.Path
import org.http4k.lens.Query
import org.http4k.lens.int
import org.http4k.lens.string
import org.http4k.lens.uuid

data class CreateEquipmentRequest(
    val Equipment: String,
    val Category: String,
    val GuaranteeDate: String,
    val Price: Double,
    val Location: String,
    val ResponsiblePerson: String,
    val User: String? = null,
    val Operation: String,
    val Text: String,
)

data class PatchEquipmentRequest(
    val Equipment: String? = null,
    val Category: String? = null,
    val GuaranteeDate: String? = null,
    val Price: Double? = null,
    val Location: String? = null,
    val ResponsiblePerson: String? = null,
    val User: String? = null,
    val Operation: String,
    val Text: String,
)

data class CreateUserRequest(
    val name: String,
    val email: String,
    val position: String,
    val role: String,
)

object Lenses {
    val equipmentId = Path.uuid().of("equipment-id")
    val logId = Path.uuid().of("log-id")

    val page = Query.int().defaulted("page", 1)
    val recordsPerPage = Query.int().defaulted("records-per-page", 10)

    val category = Query.string().optional("category")

    val timeRaw = Query.string().required("time")

    val byType = Query.string().required("by-type")
}
