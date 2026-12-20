package ru.yarsu

import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.lens.LensFailure
import org.http4k.routing.path
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

// fun getCurrentUser(
//    request: Request,
//    userList: List<User>,
// ): User? {
//    val authHeader = request.header("Authorization")
//    val token =
//        authHeader?.takeIf { it.startsWith("Bearer ") }?.substring(7)
//            ?: return null
//
//    val userId =
//        AuthService.getUserIdFromToken(token)
//            ?: return null
//
//    return userList.find { it.id == userId }
// }

fun authenticateUser(
    request: Request,
    userList: List<User>,
): Pair<Response?, User?> {
    val authHeader = request.header("Authorization")

    // 1. Токен вообще не передан или заголовок некорректный
    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
        val errorResponse =
            Response(Status.UNAUTHORIZED)
                .header("WWW-Authenticate", "Bearer") // Чистый Bearer по RFC
                .withJson(mapOf("error" to "Missing or malformed access token"))
        return Pair(errorResponse, null)
    }

    val token = authHeader.substring(7)
    val userId = AuthService.getUserIdFromToken(token)

    // 2. Токен передан, но он невалидный (истек, изменен, плохой ключ)
    if (userId == null) {
        val errorResponse =
            Response(Status.UNAUTHORIZED)
                .header("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                .withJson(mapOf("error" to "Invalid token"))
        return Pair(errorResponse, null)
    }

    val currentUser = userList.find { it.id == userId }

    // 3. Токен валидный, но пользователя с таким ID нет в системе
    if (currentUser == null) {
        val errorResponse =
            Response(Status.UNAUTHORIZED)
                .header("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                .withJson(mapOf("error" to "User not found"))
        return Pair(errorResponse, null)
    }

    // Все проверки пройдены успешно
    return Pair(null, currentUser)
}

fun handleGetEquipment(
    request: Request,
    equipmentList: List<Equipment>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError

    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)

        if (page < 1) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Некорректное значение параметра page. Ожидается натуральное число"}""")
        }

        if (perPage !in listOf(5, 10, 20, 50)) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Количество записей на странице должно быть: 5, 10, 20 или 50"}""")
        }

        val sorted = sortEquipment(equipmentList)
        val start = (page - 1) * perPage
        val end = minOf(start + perPage, sorted.size)
        val paged = if (start < sorted.size) sorted.subList(start, end) else emptyList()

        val json = equipmentListJsonArray(paged)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"${e.message}"}""")
    }
}

fun handleGetEquipmentById(
    request: Request,
    equipmentList: List<Equipment>,
    logList: List<LogEntry>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    return try {
        val id = Lenses.equipmentId(request)
        val found = equipmentList.find { it.id == id }

        if (found == null) {
            return Response(Status.NOT_FOUND).withJson(mapOf("EquipmentId" to "$id", "error" to "Элемент техники не найден"))
        }

        val equipmentLogs = logList.filter { it.equipment == id }

        val sortedLogs =
            equipmentLogs.sortedWith(
                compareByDescending<LogEntry> { it.logDateTime }
                    .thenBy { it.id },
            )

        val json = equipmentByIdJsonStr(found, sortedLogs, userList)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"error": "Некорректный формат 'equipment-id'. Ожидается UUID."}""")
    } catch (e: IllegalArgumentException) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error": "Некорректный формат 'equipment-id': ${e.message}. Ожидается UUID."}""")
    }
}

fun handleGetUnusedEquipment(
    request: Request,
    equipmentList: List<Equipment>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)

        if (page < 1) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Некорректное значение параметра page. Ожидается натуральное число"}""")
        }

        if (perPage !in listOf(5, 10, 20, 50)) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Количество записей на странице должно быть: 5, 10, 20 или 50"}""")
        }

        val categoriesRaw = Lenses.category(request)
        val categories =
            categoriesRaw
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?.takeIf { it.isNotEmpty() }

        if (categoriesRaw != null) {
            val rawCategories = categoriesRaw.split(",").map { it }

            for (rawCategory in rawCategories) {
                val trimmed = rawCategory.trim()
                if (trimmed.isEmpty()) continue
                if (rawCategory != trimmed) {
                    return Response(Status.BAD_REQUEST)
                        .withJson(
                            mapOf("Error" to "Некорректное значение параметра category: '$rawCategory' (содержит пробелы или табуляции)"),
                        )
                }
                if (trimmed !in listOf("Монитор", "Телефон", "Принтер", "Другое", "ПК")) {
                    return Response(Status.BAD_REQUEST)
                        .withJson(mapOf("Error" to "Некорректное значение параметра category: $trimmed"))
                }
            }
        }

        val sortedAndFiltred =
            sortEquipment(equipmentList).filter {
                !it.isUsed && (categories == null || it.category in categories)
            }
        val start = (page - 1) * perPage
        val end = minOf(start + perPage, sortedAndFiltred.size)
        val paged = if (start < sortedAndFiltred.size) sortedAndFiltred.subList(start, end) else emptyList()

        val json = equipmentListJsonArray(paged, isUsedFlag = false)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"${e.message}"}""")
    }
}

fun handleGetEquipmentToReplace(
    request: Request,
    equipmentList: List<Equipment>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can edit log entries"))
    }
    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)

        if (page < 1) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Некорректное значение параметра page. Ожидается натуральное число"}""")
        }

        if (perPage !in listOf(5, 10, 20, 50)) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Количество записей на странице должно быть: 5, 10, 20 или 50"}""")
        }

        val timeStr = Lenses.timeRaw(request)

        val dateTime =
            try {
                LocalDateTime.parse(timeStr, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            } catch (e: Exception) {
                return Response(Status.BAD_REQUEST)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .body("""{"Error": "Некорректный формат time. Ожидается ISO дата-время: $timeStr"}""")
            }

        val targetDate = dateTime.toLocalDate()

        val sortedAndFiltred =
            sortEquipment(equipmentList).filter {
                !it.guaranteeDate.isAfter(targetDate)
            }

        val start = (page - 1) * perPage
        val end = minOf(start + perPage, sortedAndFiltred.size)
        val paged = if (start < sortedAndFiltred.size) sortedAndFiltred.subList(start, end) else emptyList()

        val json = equipmentListJsonArray(paged, isUsedFlag = false, guaranteeDateFlag = true)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"${e.message}"}""")
    }
}

fun handleGetStatistic(
    request: Request,
    equipmentList: List<Equipment>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin" && currentUser.role != "Manager") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin and manager can edit log entries"))
    }
    return try {
        val mode = Lenses.byType(request)

        if (mode !in listOf("category", "person")) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Параметр by-type указан некорректно. Ожидается category или person"}""")
        }

        val statList = statList(equipmentList, userList, mode)
        val sorted = sortStatistic(statList, mode)

        val json = statListJsonArray(sorted, userList, mode)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"${e.message}"}""")
    }
}

fun handleGetLogById(
    request: Request,
    logList: List<LogEntry>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    return try {
        val id = Lenses.logId(request)
        val found = logList.find { it.id == id }

        if (found == null) {
            return Response(Status.NOT_FOUND)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"LogId": "$id"}""")
        }

        val json = logByIdJsonStr(found, userList)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error": "Некорректный формат 'log-id'. Ожидается UUID."}""")
    } catch (e: IllegalArgumentException) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error": "Некорректный формат 'log-id': ${e.message}. Ожидается UUID."}""")
    }
}

fun handleGetUsers(
    request: Request,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    val sorted = sortUsers(userList)
    return try {
        val json = usersListJsonArray(sorted)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"${e.message}"}""")
    }
}

fun handlePostEquipment(
    request: Request,
    equipmentList: MutableList<Equipment>,
    logList: MutableList<LogEntry>,
    userList: MutableList<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can add equipment"))
    }

    val (errors, createRequest) = validatePostRequest(request, userList)

    if (errors.isNotEmpty()) {
        if (errors.containsKey("")) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body(objectMapper.writeValueAsString(mapOf("Value" to "{", "Error" to "Missing a name for object member.")))
        }
        return Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(objectMapper.writeValueAsString(errors))
    }

    val newId = UUID.randomUUID()
    val userUuid = createRequest?.User?.let { UUID.fromString(it) }
    val isUsed = userUuid != null

    val newEquipment =
        Equipment(
            id = newId,
            equipment = createRequest!!.Equipment,
            category = createRequest.Category,
            guaranteeDate = LocalDate.parse(createRequest.GuaranteeDate),
            isUsed = isUsed,
            price = createRequest.Price,
            location = createRequest.Location,
            responsiblePerson = currentUser.id,
            user = userUuid,
        )

    val logId = UUID.randomUUID()
    val newLog =
        LogEntry(
            id = logId,
            equipment = newId,
            responsiblePerson = currentUser.id,
            operation = createRequest.Operation,
            text = createRequest.Text,
            logDateTime = LocalDateTime.now(),
        )

    logList.add(newLog)
    equipmentList.add(newEquipment)

    return Response(Status.CREATED).withJson(
        mapOf(
            "EquipmentId" to newId.toString(),
            "LogId" to logId.toString(),
        ),
    )
}

fun handlePatchEquipment(
    request: Request,
    equipmentList: MutableList<Equipment>,
    logList: MutableList<LogEntry>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError

    val equipmentId =
        try {
            Lenses.equipmentId(request)
        } catch (e: LensFailure) {
            return Response(Status.BAD_REQUEST)
                .withJson(mapOf("Error" to "Некорректный ID: ${e.message}"))
        }

    val index = equipmentList.indexOfFirst { it.id == equipmentId }
    if (index == -1) {
        return Response(Status.NOT_FOUND)
            .withJson(mapOf("Error" to "Equipment not found"))
    }

    val oldEquipment = equipmentList[index]

    when (currentUser!!.role) {
        "User" -> {
            if (oldEquipment.user != currentUser.id) {
                return Response(Status.UNAUTHORIZED)
                    .withJson(mapOf("Error" to "You can only edit equipment you use"))
            }
        }

        "Admin" -> {
            if (oldEquipment.responsiblePerson != currentUser.id) {
                return Response(Status.UNAUTHORIZED)
                    .withJson(mapOf("Error" to "You can only edit equipment you are responsible for"))
            }
        }

        else -> {
            return Response(Status.UNAUTHORIZED)
                .withJson(mapOf("Error" to "Unknown role: ${currentUser.role}"))
        }
    }

    val (errors, patchRequest) = validatePatchRequest(request, userList, currentUser.role)

    if (errors.isNotEmpty()) {
        if (errors.containsKey("")) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body(objectMapper.writeValueAsString(mapOf("Value" to "{", "Error" to "Missing a name for object member.")))
        }
        return Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(objectMapper.writeValueAsString(errors))
    }

    var changed = false
    val updatedEquipment =
        when (currentUser.role) {
            "User" -> {
                val newLocation = patchRequest?.Location
                if (newLocation != null && newLocation != oldEquipment.location) {
                    changed = true
                    oldEquipment.copy(location = newLocation)
                } else {
                    oldEquipment
                }
            }

            "Admin" -> {
                val oldCopy = oldEquipment
                val updated =
                    oldEquipment.copy(
                        equipment = patchRequest?.Equipment ?: oldEquipment.equipment,
                        category = patchRequest?.Category ?: oldEquipment.category,
                        guaranteeDate = patchRequest?.GuaranteeDate?.let { LocalDate.parse(it) } ?: oldEquipment.guaranteeDate,
                        price = patchRequest?.Price ?: oldEquipment.price,
                        location = patchRequest?.Location ?: oldEquipment.location,
                        responsiblePerson = patchRequest?.ResponsiblePerson?.let { UUID.fromString(it) } ?: oldEquipment.responsiblePerson,
                        user =
                            if (patchRequest?.User != null) {
                                if (patchRequest.User.isBlank()) null else UUID.fromString(patchRequest.User)
                            } else {
                                oldEquipment.user
                            },
                        isUsed =
                            if (patchRequest?.User != null) {
                                patchRequest.User.isNotBlank()
                            } else {
                                oldEquipment.isUsed
                            },
                    )
                if (updated != oldCopy) {
                    changed = true
                }

                updated
            }

            else -> {
                oldEquipment
            }
        }

    if (changed) {
        val logId = UUID.randomUUID()
        val newLog =
            LogEntry(
                id = logId,
                equipment = equipmentId,
                responsiblePerson = currentUser.id, // МОЛ — текущий пользователь
                operation = patchRequest?.Operation ?: "Редактирование",
                text = patchRequest?.Text ?: "Изменены данные оборудования",
                logDateTime = LocalDateTime.now(),
            )

        logList.add(newLog)

        equipmentList[index] = updatedEquipment
        return Response(Status.CREATED).withJson(mapOf("LogId" to logId.toString()))
    }

    return Response(Status.NO_CONTENT)
}

fun handleDeleteEquipment(
    request: Request,
    equipmentList: MutableList<Equipment>,
    logList: MutableList<LogEntry>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can delete equipment"))
    }

    return try {
        val id = Lenses.equipmentId(request)

        val index = equipmentList.indexOfFirst { it.id == id }
        if (index == -1) {
            return Response(Status.NOT_FOUND)
                .withJson(mapOf("EquipmentId" to "$id", "Error" to "Элемент техники не найден"))
        }

        val equipment = equipmentList[index]

        if (equipment.responsiblePerson != currentUser.id) {
            return Response(Status.UNAUTHORIZED)
                .withJson(mapOf("Error" to "You can only delete equipment you are responsible for"))
        }

        val logId = UUID.randomUUID()
        val newLog =
            LogEntry(
                id = logId,
                equipment = id,
                responsiblePerson = currentUser.id,
                operation = "Списание: ${equipment.equipment}",
                text = "",
                logDateTime = LocalDateTime.now(),
            )

        logList.add(newLog)
        equipmentList.removeAt(index)

        Response(Status.OK).withJson(mapOf("LogId" to logId.toString()))
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST)
            .withJson(mapOf("Error" to "Некорректный ID: ${e.message}"))
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST)
            .withJson(mapOf("Error" to e.message))
    }
}

fun handlePutLog(
    request: Request,
    logList: MutableList<LogEntry>,
    userList: List<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can edit log entries"))
    }

    return try {
        val id = Lenses.logId(request)

        val index = logList.indexOfFirst { it.id == id }
        if (index == -1) {
            return Response(Status.NOT_FOUND).withJson(
                mapOf("LogId" to id.toString()),
            )
        }

        val oldLog = logList[index]

        if (oldLog.responsiblePerson != currentUser.id) {
            return Response(Status.UNAUTHORIZED)
                .withJson(mapOf("Error" to "You can only edit log entries you are responsible for"))
        }

        val bodyString = request.bodyString()
        val formParams = mutableMapOf<String, String>()

        if (bodyString.isNotBlank()) {
            bodyString.split("&").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val key = part.substring(0, idx)
                    val value = java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                    formParams[key] = value
                }
            }
        }

        val operation = formParams["Operation"]
        val text = formParams["Text"]

        val errors = mutableMapOf<String, Map<String, String?>>()

        if (operation == null) {
            errors["Operation"] = mapOf("Value" to null, "Error" to "Отсутствует поле")
        } else if (operation.isBlank()) {
            errors["Operation"] = mapOf("Value" to operation, "Error" to "Поле не может быть пустым")
        }

        if (text == null) {
            errors["Text"] = mapOf("Value" to null, "Error" to "Отсутствует поле")
        } else if (text.isBlank()) {
            errors["Text"] = mapOf("Value" to text, "Error" to "Поле не может быть пустым")
        }

        if (errors.isNotEmpty()) {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body(objectMapper.writeValueAsString(errors))
        }

        val updatedLog =
            oldLog.copy(
                operation = operation!!.trim(),
                text = text!!.trim(),
            )
        logList[index] = updatedLog

        Response(Status.NO_CONTENT)
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST).withJson(
            mapOf("Error" to "Некорректное значение переданного параметра. Ожидается UUID"),
        )
    } catch (e: Exception) {
        Response(Status.BAD_REQUEST).withJson(
            mapOf("Error" to e.message),
        )
    }
}

fun handlePostUser(
    request: Request,
    userList: MutableList<User>,
): Response {
    val (authError, currentUser) = authenticateUser(request, userList)
    if (authError != null) return authError

    if (currentUser!!.role != "Manager") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only manager can add users"))
    }

    // Используем валидацию
    val (errors, createUserRequest) = validatePostUserRequest(request, userList)

    if (errors.isNotEmpty()) {
        if (errors.containsKey("")) {
            return Response(Status.BAD_REQUEST)
                .withJson(mapOf("Error" to "Invalid JSON"))
        }
        return Response(Status.BAD_REQUEST)
            .withJson(errors)
    }

    val newId = UUID.randomUUID()
    val newUser =
        User(
            id = newId,
            name = createUserRequest!!.name,
            registrationDateTime = LocalDateTime.now(),
            email = createUserRequest.email,
            position = createUserRequest.position,
            role = createUserRequest.role,
        )

    userList.add(newUser)

    return Response(Status.CREATED)
        .withJson(mapOf("Id" to newId.toString()))
}
