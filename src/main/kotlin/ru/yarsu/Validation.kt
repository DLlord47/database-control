package ru.yarsu

import com.fasterxml.jackson.core.type.TypeReference
import org.http4k.core.Request
import java.time.LocalDate
import java.util.UUID

private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

fun validatePostRequest(
    request: Request,
    userList: List<User>,
): Pair<Map<String, Map<String, Any?>>, CreateEquipmentRequest?> {
    val errors = mutableMapOf<String, Map<String, Any?>>()

    fun addError(
        field: String,
        value: Any?,
        error: String,
    ) {
        errors[field] = mapOf("Value" to value, "Error" to error)
    }

    val jsonMap =
        try {
            objectMapper.readValue<Map<String, Any?>>(request.bodyString(), object : TypeReference<Map<String, Any?>>() {})
        } catch (e: Exception) {
            addError("", null, "Invalid JSON")
            return errors to null
        }

    val requiredFields = listOf("Equipment", "Category", "GuaranteeDate", "Price", "Location", "Operation")

    for (field in requiredFields) {
        if (!jsonMap.containsKey(field)) {
            addError(field, null, "Отсутствует поле")
        }
    }

    fun getString(
        field: String,
        required: Boolean = true,
        special: Boolean = false,
    ): String? {
        val value = jsonMap[field]
        return when {
            !jsonMap.containsKey(field) && required -> {
                null
            }

            value == null && !required -> {
                null
            }

            value == null && special -> {
                addError(field, null, "NULL-значение")
                null
            }

            value == null && required -> {
                addError(field, null, "Отсутствует поле")
                null
            }

            value is String -> {
//                if (required && value.isBlank()) {
//                    addError(field, value, "Поле не может быть пустым")
//                    null
//                } else {
//                    value
//                }
                value
            }

            else -> {
                addError(field, value, "Ожидается строка")
                null
            }
        }
    }

    val equipmentRaw = jsonMap["Equipment"]
    val equipment =
        when {
            equipmentRaw == null -> {
                addError("Equipment", null, "Отсутствует поле")
                null
            }

            equipmentRaw !is String -> {
                addError("Equipment", equipmentRaw, "Ожидается строка")
                null
            }

            equipmentRaw.isBlank() -> {
                addError("Equipment", equipmentRaw, "Поле не может быть пустым")
                null
            }

            else -> {
                equipmentRaw
            }
        }

    val category =
        getString("Category", special = true)?.let { cat ->
            val valid = listOf("Монитор", "ПК", "Телефон", "Принтер", "Другое")
            if (cat in valid) {
                cat
            } else {
                addError("Category", cat, "Допустимые значения: $valid")
                null
            }
        }

    val guaranteeDate =
        getString("GuaranteeDate")?.let { date ->
            try {
                LocalDate.parse(date)
                date
            } catch (e: Exception) {
                addError("GuaranteeDate", date, "Ожидается дата в формате YYYY-MM-DD")
                null
            }
        }

    val price =
        when (val p = jsonMap["Price"]) {
            null -> {
                addError("Price", null, "Отсутствует поле")
                null
            }

            is Number -> {
                if (p.toDouble() < 0) {
                    addError("Price", p, "Цена не может быть отрицательной")
                    null
                } else {
                    p.toDouble()
                }
            }

            else -> {
                addError("Price", p, "Ожидается число")
                null
            }
        }

    val location = getString("Location")

    val user =
        when (val u = jsonMap["User"]) {
            null -> {
                null
            }

            is String -> {
                if (u.isBlank()) {
                    null
                } else {
                    try {
                        val uuid = UUID.fromString(u)
                        if (userList.any { it.id == uuid }) {
                            u
                        } else {
                            addError("User", u, "Пользователь не найден")
                            null
                        }
                    } catch (e: Exception) {
                        addError("User", u, "Ожидается корректный UUID")
                        null
                    }
                }
            }

            else -> {
                addError("User", u, "Ожидается строка или null")
                null
            }
        }

    val operation =
        getString("Operation")?.let { op ->
            if (op.isBlank()) {
                addError("Operation", op, "Поле не может быть пустым")
                null
            } else {
                op
            }
        }

    val text = getString("Text", required = false, special = true) ?: ""

    if (errors.isNotEmpty()) {
        return errors to null
    }

    val createRequest =
        CreateEquipmentRequest(
            Equipment = equipment!!,
            Category = category!!,
            GuaranteeDate = guaranteeDate!!,
            Price = price!!,
            Location = location!!,
            ResponsiblePerson = "",
            User = user,
            Operation = operation!!,
            Text = text,
        )

    return return emptyMap<String, Map<String, Any?>>() to createRequest
}

fun validatePatchRequest(
    request: Request,
    userList: List<User>,
    currentUserRole: String,
): Pair<Map<String, Map<String, Any?>>, PatchEquipmentRequest?> {
    val errors = mutableMapOf<String, Map<String, Any?>>()

    fun addError(
        field: String,
        value: Any?,
        error: String,
    ) {
        errors[field] = mapOf("Value" to value, "Error" to error)
    }

    val jsonMap =
        try {
            objectMapper.readValue<Map<String, Any?>>(request.bodyString(), object : TypeReference<Map<String, Any?>>() {})
        } catch (e: Exception) {
            addError("", null, "Invalid JSON")
            return errors to null
        }

    val allowedFields =
        when (currentUserRole) {
            "User" -> {
                setOf("Location", "Operation", "Text")
            }

            "Admin" -> {
                setOf(
                    "Equipment",
                    "Category",
                    "GuaranteeDate",
                    "Price",
                    "Location",
                    "ResponsiblePerson",
                    "User",
                    "Operation",
                    "Text",
                )
            }

            else -> {
                emptySet()
            }
        }

    for (field in jsonMap.keys) {
        if (field !in allowedFields) {
            addError(field, jsonMap[field], "Поле '$field' нельзя изменять с ролью $currentUserRole")
        }
    }

    val operation =
        when (val op = jsonMap["Operation"]) {
            null -> {
                addError("Operation", null, "Отсутствует поле")
                null
            }

            is String -> {
                if (op.isBlank()) {
                    addError("Operation", op, "Поле не может быть пустым")
                    null
                } else {
                    op
                }
            }

            else -> {
                addError("Operation", op, "Ожидается строка")
                null
            }
        }

    val text =
        when (val tx = jsonMap["Text"]) {
            null -> {
                addError("Text", null, "Отсутствует поле")
                null
            }

            is String -> {
                tx
            }

            else -> {
                addError("Text", tx, "Ожидается строка")
                null
            }
        }

    fun getString(
        field: String,
        special: Boolean = false,
    ): String? {
        if (!jsonMap.containsKey(field)) {
            return null
        }
        val value = jsonMap[field]
        return when {
            value == null && special -> {
                addError(field, null, "NULL-значение")
                null
            }

            value == null -> {
                null
            }

            value !is String -> {
                addError(field, value, "Ожидается строка")
                null
            }

            else -> {
                value
            }
        }
    }

    val equipmentRaw = jsonMap["Equipment"]
    val equipment =
        when {
            !jsonMap.containsKey("Equipment") -> {
                null
            }

            equipmentRaw == null -> {
                addError("Equipment", null, "NULL-значение")
                null
            }

            equipmentRaw !is String -> {
                addError("Equipment", equipmentRaw, "Ожидается строка")
                null
            }

            equipmentRaw.isBlank() -> {
                addError("Equipment", equipmentRaw, "Поле не может быть пустым")
                null
            }

            else -> {
                equipmentRaw
            }
        }

    val category =
        getString("Category", special = true)?.let { cat ->
            val valid = listOf("Монитор", "ПК", "Телефон", "Принтер", "Другое")
            if (cat in valid) {
                cat
            } else {
                addError("Category", cat, "Допустимые значения: $valid")
                null
            }
        }

    val guaranteeDate =
        getString("GuaranteeDate")?.let { date ->
            try {
                LocalDate.parse(date)
                date
            } catch (e: Exception) {
                addError("GuaranteeDate", date, "Ожидается дата в формате YYYY-MM-DD")
                null
            }
        }

    val price =
        when (val p = jsonMap["Price"]) {
            null -> {
                null
            }

            is Number -> {
                if (p.toDouble() < 0) {
                    addError("Price", p, "Цена не может быть отрицательной")
                    null
                } else {
                    p.toDouble()
                }
            }

            else -> {
                addError("Price", p, "Ожидается число")
                null
            }
        }

    val location = getString("Location")

    val responsiblePerson =
        getString("ResponsiblePerson")?.let { rp ->
            try {
                UUID.fromString(rp)
                rp
            } catch (e: Exception) {
                addError("ResponsiblePerson", rp, "Ожидается корректный UUID")
                null
            }
        }

    val user =
        when (val u = jsonMap["User"]) {
            null -> {
                null
            }

            is String -> {
                if (u.isBlank()) {
                    ""
                } else {
                    try {
                        val uuid = UUID.fromString(u)
                        if (userList.any { it.id == uuid }) {
                            u
                        } else {
                            addError("User", u, "Пользователь не найден")
                            null
                        }
                    } catch (e: Exception) {
                        addError("User", u, "Ожидается корректный UUID")
                        null
                    }
                }
            }

            else -> {
                addError("User", u, "Ожидается строка или null")
                null
            }
        }

    if (errors.isNotEmpty()) {
        return errors to null
    }

    val patchRequest =
        PatchEquipmentRequest(
            Equipment = equipment,
            Category = category,
            GuaranteeDate = guaranteeDate,
            Price = price,
            Location = location,
            ResponsiblePerson = responsiblePerson,
            User = user,
            Operation = operation!!,
            Text = text!!,
        )

    return emptyMap<String, Map<String, Any?>>() to patchRequest
}

fun validatePostUserRequest(
    request: Request,
    userList: List<User>,
): Pair<Map<String, Map<String, Any?>>, CreateUserRequest?> {
    val errors = mutableMapOf<String, Map<String, Any?>>()

    fun addError(
        field: String,
        value: Any?,
        error: String,
    ) {
        errors[field] = mapOf("Value" to value, "Error" to error)
    }

    val jsonMap =
        try {
            objectMapper.readValue<Map<String, Any?>>(request.bodyString(), object : TypeReference<Map<String, Any?>>() {})
        } catch (e: Exception) {
            addError("", null, "Invalid JSON")
            return errors to null
        }

    val requiredFields = listOf("Name", "Email", "Position", "Role")
    for (field in requiredFields) {
        if (!jsonMap.containsKey(field)) {
            addError(field, null, "Отсутствует поле")
        }
    }

    val name =
        when (val n = jsonMap["Name"]) {
            null -> {
                addError("Name", null, "Отсутствует поле")
                null
            }

            is String -> {
                if (n.isBlank()) {
                    addError("Name", n, "Поле не может быть пустым")
                    null
                } else {
                    n
                }
            }

            else -> {
                addError("Name", n, "Ожидается строка")
                null
            }
        }

    val email =
        when (val e = jsonMap["Email"]) {
            null -> {
                addError("Email", null, "Отсутствует поле")
                null
            }

            is String -> {
                if (e.isBlank()) {
                    addError("Email", e, "Поле не может быть пустым")
                    null
                } else {
                    e
                }
            }

            else -> {
                addError("Email", e, "Ожидается строка")
                null
            }
        }

    val position =
        when (val p = jsonMap["Position"]) {
            null -> {
                addError("Position", null, "Отсутствует поле")
                null
            }

            is String -> {
                if (p.isBlank()) {
                    addError("Position", p, "Поле не может быть пустым")
                    null
                } else {
                    p
                }
            }

            else -> {
                addError("Position", p, "Ожидается строка")
                null
            }
        }

    val role =
        when (val r = jsonMap["Role"]) {
            null -> {
                addError("Role", null, "Отсутствует поле")
                null
            }

            is String -> {
                val validRoles = listOf("User", "Admin", "Manager")
                if (r !in validRoles) {
                    addError("Role", r, "Допустимые значения: ${validRoles.joinToString()}")
                    null
                } else {
                    r
                }
            }

            else -> {
                addError("Role", r, "Ожидается строка")
                null
            }
        }

    if (email != null && !EMAIL_REGEX.matches(email.trim())) {
        addError("Email", email, "Некорректный формат email")
    }

    if (email != null && userList.any { it.email.equals(email, ignoreCase = true) }) {
        addError("Email", email, "Пользователь с таким email уже существует")
    }

    if (errors.isNotEmpty()) {
        return errors to null
    }

    val createUserRequest =
        CreateUserRequest(
            name = name!!,
            email = email!!,
            position = position!!,
            role = role!!,
        )

    return emptyMap<String, Map<String, Any?>>() to createUserRequest
}
