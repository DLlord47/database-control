package ru.yarsu

import db.DbModule
import db.exception.AccessDeniedException
import db.exception.AlreadyWrittenOffException
import db.exception.DataIntegrityException
import db.exception.DuplicateEmailException
import db.exception.NotFoundException
import db.model.CreateEquipmentCommand
import db.model.EquipmentStatus
import db.model.PatchEquipmentCommand
import db.model.RegisterUserCommand
import db.service.UserService
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.lens.LensFailure
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

private val EQUIPMENT_CATEGORIES = listOf("Монитор", "Телефон", "Принтер", "Другое", "ПК")
private val RECORDS_PER_PAGE_VALUES = listOf(5, 10, 20, 50)

private fun jsonError(
    status: Status,
    message: String,
): Response = Response(status).withJson(mapOf("Error" to message))

private fun badRequest(error: Throwable): Response = jsonError(Status.BAD_REQUEST, error.message ?: "Некорректный запрос")

fun authenticateUser(
    request: Request,
    users: UserService,
): Pair<Response?, User?> {
    val authHeader = request.header("Authorization")

    // 1. Токен вообще не передан или заголовок некорректный
    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
        val errorResponse =
            Response(Status.UNAUTHORIZED)
                .header("WWW-Authenticate", "Bearer")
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

    val currentUser = users.findById(userId)?.toApiUser()

    // 3. Токен валидный, но пользователя с таким ID нет в системе
    if (currentUser == null) {
        val errorResponse =
            Response(Status.UNAUTHORIZED)
                .header("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                .withJson(mapOf("error" to "User not found"))
        return Pair(errorResponse, null)
    }

    return Pair(null, currentUser)
}

private fun validatePagination(
    page: Int,
    perPage: Int,
): Response? {
    if (page < 1) {
        return Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"Некорректное значение параметра page. Ожидается натуральное число"}""")
    }
    if (perPage !in RECORDS_PER_PAGE_VALUES) {
        return Response(Status.BAD_REQUEST)
            .header("Content-Type", "application/json; charset=utf-8")
            .body("""{"Error":"Количество записей на странице должно быть: 5, 10, 20 или 50"}""")
    }
    return null
}

fun handleGetEquipment(
    request: Request,
    db: DbModule,
): Response {
    val (authError, _) = authenticateUser(request, db.userService)
    if (authError != null) return authError

    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)
        validatePagination(page, perPage)?.let { return it }

        val items = db.equipmentService.listPage(page, perPage).map { it.toApiEquipment() }
        val json = equipmentListJsonArray(items)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handleGetEquipmentById(
    request: Request,
    db: DbModule,
): Response {
    val (authError, _) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    return try {
        val id = Lenses.equipmentId(request)
        val details = db.equipmentService.getDetails(id)

        if (details == null || details.equipment.status != EquipmentStatus.ACTIVE) {
            return Response(Status.NOT_FOUND)
                .withJson(mapOf("EquipmentId" to "$id", "error" to "Элемент техники не найден"))
        }

        val userList = db.userService.listSorted().map { it.toApiUser() }
        val json =
            equipmentByIdJsonStr(
                details.equipment.toApiEquipment(),
                details.logs.map { it.toApiLog() },
                userList,
            )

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
    db: DbModule,
): Response {
    val (authError, _) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)
        validatePagination(page, perPage)?.let { return it }

        val categoriesRaw = Lenses.category(request)
        val categories =
            categoriesRaw
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?.takeIf { it.isNotEmpty() }
                ?.toSet()

        if (categoriesRaw != null) {
            for (rawCategory in categoriesRaw.split(",")) {
                val trimmed = rawCategory.trim()
                if (trimmed.isEmpty()) continue
                if (rawCategory != trimmed) {
                    return Response(Status.BAD_REQUEST)
                        .withJson(
                            mapOf(
                                "Error" to
                                    "Некорректное значение параметра category: '$rawCategory' " +
                                    "(содержит пробелы или табуляции)",
                            ),
                        )
                }
                if (trimmed !in EQUIPMENT_CATEGORIES) {
                    return Response(Status.BAD_REQUEST)
                        .withJson(mapOf("Error" to "Некорректное значение параметра category: $trimmed"))
                }
            }
        }

        val items =
            db.equipmentService
                .listPage(
                    page = page,
                    perPage = perPage,
                    onlyUnused = true,
                    categories = categories,
                ).map { it.toApiEquipment() }
        val json = equipmentListJsonArray(items, isUsedFlag = false)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handleGetEquipmentToReplace(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can edit log entries"))
    }
    return try {
        val page = Lenses.page(request)
        val perPage = Lenses.recordsPerPage(request)
        validatePagination(page, perPage)?.let { return it }

        val timeStr = Lenses.timeRaw(request)
        val targetDate =
            try {
                LocalDateTime.parse(timeStr, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toLocalDate()
            } catch (e: Exception) {
                return Response(Status.BAD_REQUEST)
                    .withJson(mapOf("Error" to "Некорректный формат time. Ожидается ISO дата-время: $timeStr"))
            }

        val items =
            db.equipmentService
                .listPage(page = page, perPage = perPage, guaranteeBefore = targetDate)
                .map { it.toApiEquipment() }
        val json = equipmentListJsonArray(items, isUsedFlag = false, guaranteeDateFlag = true)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handleGetStatistic(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin" && currentUser.role != "Manager") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin and manager can edit log entries"))
    }
    return try {
        val mode = Lenses.byType(request)

        if (mode != "category" && mode != "person") {
            return Response(Status.BAD_REQUEST)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"Error":"Параметр by-type указан некорректно. Ожидается category или person"}""")
        }

        val stats =
            when (mode) {
                "category" -> db.statisticsService.byCategory().map { it.toApiStat() }
                else -> db.statisticsService.byPerson().map { it.toApiStat() }
            }
        val sorted = sortStatistic(stats, mode)
        val userList = db.userService.listSorted().map { it.toApiUser() }
        val json = statListJsonArray(sorted, userList, mode)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handleGetLogById(
    request: Request,
    db: DbModule,
): Response {
    val (authError, _) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    return try {
        val id = Lenses.logId(request)
        val found = db.logService.getById(id)

        if (found == null) {
            return Response(Status.NOT_FOUND)
                .header("Content-Type", "application/json; charset=utf-8")
                .body("""{"LogId": "$id"}""")
        }

        val userList = db.userService.listSorted().map { it.toApiUser() }
        val json = logByIdJsonStr(found.toApiLog(), userList)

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
    db: DbModule,
): Response {
    val (authError, _) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    val sorted = db.userService.listSorted().map { it.toApiUser() }
    return try {
        val json = usersListJsonArray(sorted)

        Response(Status.OK)
            .header("Content-Type", "application/json; charset=utf-8")
            .body(json)
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handlePostEquipment(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can add equipment"))
    }

    val userList = db.userService.listSorted().map { it.toApiUser() }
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

    return try {
        val result =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = createRequest!!.Equipment,
                    category = createRequest.Category,
                    guaranteeDate = LocalDate.parse(createRequest.GuaranteeDate),
                    price = BigDecimal.valueOf(createRequest.Price),
                    location = createRequest.Location,
                    responsiblePerson = currentUser.id,
                    user = createRequest.User?.let(UUID::fromString),
                    operation = createRequest.Operation,
                    text = createRequest.Text,
                ),
            )

        Response(Status.CREATED).withJson(
            mapOf(
                "EquipmentId" to result.equipmentId.toString(),
                "LogId" to result.logId.toString(),
            ),
        )
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handlePatchEquipment(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError

    val equipmentId =
        try {
            Lenses.equipmentId(request)
        } catch (e: LensFailure) {
            return Response(Status.BAD_REQUEST)
                .withJson(mapOf("Error" to "Некорректный ID: ${e.message}"))
        }

    val existing =
        try {
            db.equipmentService.getById(equipmentId)
        } catch (e: Exception) {
            return badRequest(e)
        }
    if (existing == null || existing.status != EquipmentStatus.ACTIVE) {
        return Response(Status.NOT_FOUND)
            .withJson(mapOf("Error" to "Equipment not found"))
    }

    when (currentUser!!.role) {
        "User" -> {
            if (existing.user != currentUser.id) {
                return Response(Status.UNAUTHORIZED)
                    .withJson(mapOf("Error" to "You can only edit equipment you use"))
            }
        }

        "Admin" -> {
            if (existing.responsiblePerson != currentUser.id) {
                return Response(Status.UNAUTHORIZED)
                    .withJson(mapOf("Error" to "You can only edit equipment you are responsible for"))
            }
        }

        else -> {
            return Response(Status.UNAUTHORIZED)
                .withJson(mapOf("Error" to "Unknown role: ${currentUser.role}"))
        }
    }

    val userList = db.userService.listSorted().map { it.toApiUser() }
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

    val patch = patchRequest ?: return jsonError(Status.BAD_REQUEST, "Некорректный запрос")

    return try {
        val result =
            db.equipmentService.patch(
                equipmentId = equipmentId,
                actorId = currentUser.id,
                command =
                    PatchEquipmentCommand(
                        equipment = patch.Equipment,
                        category = patch.Category,
                        guaranteeDate = patch.GuaranteeDate?.let(LocalDate::parse),
                        price = patch.Price?.let(BigDecimal::valueOf),
                        location = patch.Location,
                        responsiblePerson = patch.ResponsiblePerson?.let(UUID::fromString),
                        user = patch.User?.takeIf { it.isNotBlank() }?.let(UUID::fromString),
                        clearUser = patch.User != null && patch.User.isBlank(),
                        operation = patch.Operation,
                        text = patch.Text,
                    ),
            )

        if (result == null) {
            Response(Status.NO_CONTENT)
        } else {
            Response(Status.CREATED).withJson(mapOf("LogId" to result.logId.toString()))
        }
    } catch (e: NotFoundException) {
        Response(Status.NOT_FOUND).withJson(mapOf("Error" to "Equipment not found"))
    } catch (e: AlreadyWrittenOffException) {
        Response(Status.NOT_FOUND).withJson(mapOf("Error" to "Equipment not found"))
    } catch (e: AccessDeniedException) {
        Response(Status.UNAUTHORIZED).withJson(mapOf("Error" to e.message))
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handleDeleteEquipment(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can delete equipment"))
    }

    return try {
        val id = Lenses.equipmentId(request)
        val equipment = db.equipmentService.getById(id)
        if (equipment == null || equipment.status != EquipmentStatus.ACTIVE) {
            return Response(Status.NOT_FOUND)
                .withJson(mapOf("EquipmentId" to "$id", "Error" to "Элемент техники не найден"))
        }

        if (equipment.responsiblePerson != currentUser.id) {
            return Response(Status.UNAUTHORIZED)
                .withJson(mapOf("Error" to "You can only delete equipment you are responsible for"))
        }

        val result =
            db.equipmentService.writeOff(
                equipmentId = id,
                actorId = currentUser.id,
                operation = "Списание: ${equipment.equipment}",
                text = "",
            )

        Response(Status.OK).withJson(mapOf("LogId" to result.logId.toString()))
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST)
            .withJson(mapOf("Error" to "Некорректный ID: ${e.message}"))
    } catch (e: NotFoundException) {
        Response(Status.NOT_FOUND)
            .withJson(mapOf("EquipmentId" to "not found", "Error" to "Элемент техники не найден"))
    } catch (e: AlreadyWrittenOffException) {
        Response(Status.NOT_FOUND)
            .withJson(mapOf("EquipmentId" to "not found", "Error" to "Элемент техники не найден"))
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handlePutLog(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError
    if (currentUser!!.role != "Admin") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only admin can edit log entries"))
    }

    return try {
        val id = Lenses.logId(request)

        val oldLog = db.logService.getById(id)
        if (oldLog == null) {
            return Response(Status.NOT_FOUND).withJson(mapOf("LogId" to id.toString()))
        }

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

        db.logService.update(id, currentUser.id, operation!!, text!!)

        Response(Status.NO_CONTENT)
    } catch (e: LensFailure) {
        Response(Status.BAD_REQUEST).withJson(
            mapOf("Error" to "Некорректное значение переданного параметра. Ожидается UUID"),
        )
    } catch (e: AccessDeniedException) {
        Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "You can only edit log entries you are responsible for"))
    } catch (e: NotFoundException) {
        Response(Status.NOT_FOUND).withJson(mapOf("LogId" to "not found"))
    } catch (e: Exception) {
        badRequest(e)
    }
}

fun handlePostUser(
    request: Request,
    db: DbModule,
): Response {
    val (authError, currentUser) = authenticateUser(request, db.userService)
    if (authError != null) return authError

    if (currentUser!!.role != "Manager") {
        return Response(Status.UNAUTHORIZED)
            .withJson(mapOf("Error" to "Only manager can add users"))
    }

    // Используем валидацию
    val userList = db.userService.listSorted().map { it.toApiUser() }
    val (errors, createUserRequest) = validatePostUserRequest(request, userList)

    if (errors.isNotEmpty()) {
        if (errors.containsKey("")) {
            return Response(Status.BAD_REQUEST)
                .withJson(mapOf("Error" to "Invalid JSON"))
        }
        return Response(Status.BAD_REQUEST)
            .withJson(errors)
    }

    return try {
        val newUser =
            db.userService.register(
                RegisterUserCommand(
                    name = createUserRequest!!.name,
                    email = createUserRequest.email,
                    position = createUserRequest.position,
                    role = createUserRequest.role,
                ),
            )

        Response(Status.CREATED)
            .withJson(mapOf("Id" to newUser.id.toString()))
    } catch (e: DuplicateEmailException) {
        Response(Status.BAD_REQUEST)
            .withJson(
                mapOf(
                    "Email" to
                        mapOf(
                            "Value" to createUserRequest?.email,
                            "Error" to "Пользователь с таким email уже существует",
                        ),
                ),
            )
    } catch (e: DataIntegrityException) {
        badRequest(e)
    } catch (e: Exception) {
        badRequest(e)
    }
}
