package ru.yarsu

import com.fasterxml.jackson.databind.JsonNode
import db.DbModule
import db.TestDatabase
import db.createUser
import db.model.User
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ApplicationApiTest {
    private lateinit var db: DbModule
    private lateinit var app: HttpHandler
    private lateinit var admin: User
    private lateinit var manager: User
    private lateinit var regular: User

    @BeforeEach
    fun setUp() {
        db = TestDatabase.freshModule()
        AuthService.initialize(SECRET)
        admin = db.createUser(name = "Админ Тестов", role = "Admin")
        manager = db.createUser(name = "Менеджер Тестов", role = "Manager")
        regular = db.createUser(name = "Пользователь Тестов", role = "User")
        app = createApp(db)
    }

    @AfterEach
    fun tearDown() {
        db.close()
    }

    @Test
    fun `ping is public and protected routes require a valid token`() {
        assertEquals(200, call(Method.GET, "/ping").status.code)
        assertEquals(401, call(Method.GET, "/v3/equipment").status.code)
        assertEquals(401, call(Method.GET, "/v3/equipment", "not-a-jwt").status.code)
    }

    @Test
    fun `equipment lifecycle works through the database`() {
        val name = "Монитор LG 24\""
        val created = createdEquipment(postEquipment(name = name))
        val equipmentId = created["EquipmentId"].asText()
        val initialLogId = created["LogId"].asText()

        val list = okJson(Method.GET, "/v3/equipment?page=1&records-per-page=10", adminToken)
        assertEquals(1, list.size())
        assertEquals(equipmentId, list[0]["Id"].asText())
        assertEquals(name, list[0]["Equipment"].asText())
        assertFalse(list[0]["IsUsed"].asBoolean())

        val details = okJson(Method.GET, "/v3/equipment/$equipmentId", adminToken)
        assertEquals(name, details["Equipment"].asText())
        assertEquals("Монитор", details["Category"].asText())
        assertEquals("2028-01-01", details["GuaranteeDate"].asText())
        assertEquals(5700.0, details["Price"].asDouble(), 0.001)
        assertEquals("склад", details["Location"].asText())
        assertEquals(admin.id.toString(), details["ResponsiblePerson"].asText())
        assertEquals(admin.name, details["ResponsiblePersonName"].asText())
        assertTrue(details["User"].isNull)
        assertEquals(1, details["Log"].size())
        assertEquals(initialLogId, details["Log"][0]["id"].asText())
        assertEquals("Приобретение", details["Log"][0]["operation"].asText())

        val patched =
            call(
                Method.PATCH,
                "/v3/equipment/$equipmentId",
                adminToken,
                json(
                    mapOf(
                        "Location" to "офис, кабинет № 15",
                        "Operation" to "Перемещение",
                        "Text" to "Перенесено в кабинет",
                    ),
                ),
            )
        assertEquals(201, patched.status.code)
        val patchLogId = parseJson(patched.bodyString())["LogId"].asText()

        val afterPatch = okJson(Method.GET, "/v3/equipment/$equipmentId", adminToken)
        assertEquals("офис, кабинет № 15", afterPatch["Location"].asText())
        assertEquals(2, afterPatch["Log"].size())
        assertTrue(afterPatch["Log"].any { it["id"].asText() == patchLogId })

        val noChange =
            call(
                Method.PATCH,
                "/v3/equipment/$equipmentId",
                adminToken,
                json(
                    mapOf(
                        "Location" to "офис, кабинет № 15",
                        "Operation" to "Перемещение",
                        "Text" to "Повтор без изменений",
                    ),
                ),
            )
        assertEquals(204, noChange.status.code)

        val assigned =
            call(
                Method.PATCH,
                "/v3/equipment/$equipmentId",
                adminToken,
                json(
                    mapOf(
                        "User" to regular.id.toString(),
                        "Operation" to "Выдача",
                        "Text" to "Выдан сотруднику",
                    ),
                ),
            )
        assertEquals(201, assigned.status.code)
        val afterAssign = okJson(Method.GET, "/v3/equipment/$equipmentId", adminToken)
        assertTrue(afterAssign["IsUsed"].asBoolean())
        assertEquals(regular.id.toString(), afterAssign["User"].asText())
        assertEquals(regular.name, afterAssign["UserName"].asText())

        val cleared =
            call(
                Method.PATCH,
                "/v3/equipment/$equipmentId",
                adminToken,
                json(
                    mapOf(
                        "User" to "",
                        "Operation" to "Возврат",
                        "Text" to "Возвращён на склад",
                    ),
                ),
            )
        assertEquals(201, cleared.status.code)
        val afterClear = okJson(Method.GET, "/v3/equipment/$equipmentId", adminToken)
        assertFalse(afterClear["IsUsed"].asBoolean())
        assertTrue(afterClear["User"].isNull)

        val deleted = call(Method.DELETE, "/v3/equipment/$equipmentId", adminToken)
        assertEquals(200, deleted.status.code)
        val deleteLogId = parseJson(deleted.bodyString())["LogId"].asText()
        assertEquals(404, call(Method.GET, "/v3/equipment/$equipmentId", adminToken).status.code)
        assertEquals(404, call(Method.DELETE, "/v3/equipment/$equipmentId", adminToken).status.code)
        assertEquals(0, okJson(Method.GET, "/v3/equipment?page=1&records-per-page=10", adminToken).size())

        val writeOffLog = okJson(Method.GET, "/v3/log/$deleteLogId", adminToken)
        assertEquals("Списание: $name", writeOffLog["Operation"].asText())
        assertEquals(initialLogId, okJson(Method.GET, "/v3/log/$initialLogId", adminToken)["Id"].asText())
    }

    @Test
    fun `roles and user validation are enforced`() {
        val payload =
            json(
                mapOf(
                    "Equipment" to "Принтер",
                    "Category" to "Принтер",
                    "GuaranteeDate" to "2029-01-01",
                    "Price" to 1000,
                    "Location" to "склад",
                    "Operation" to "Приобретение",
                    "Text" to "Новый принтер",
                ),
            )
        assertEquals(401, call(Method.POST, "/v3/equipment", regularToken, payload).status.code)
        assertEquals(401, call(Method.DELETE, "/v3/equipment/${UUID.randomUUID()}", regularToken).status.code)
        assertEquals(401, call(Method.GET, "/v3/equipment/by-time?time=2030-01-01T00:00:00", regularToken).status.code)
        assertEquals(401, call(Method.GET, "/v3/equipment/statistics?by-type=category", regularToken).status.code)

        val newUser =
            mapOf(
                "Name" to "Новый Сотрудник",
                "Email" to "New.User@Example.com",
                "Position" to "Инженер",
                "Role" to "User",
            )
        assertEquals(401, call(Method.POST, "/v3/users", adminToken, json(newUser)).status.code)
        assertEquals(401, call(Method.POST, "/v3/users", regularToken, json(newUser)).status.code)

        val created = call(Method.POST, "/v3/users", managerToken, json(newUser))
        assertEquals(201, created.status.code)
        val newUserId = parseJson(created.bodyString())["Id"].asText()

        assertEquals(
            400,
            call(Method.POST, "/v3/users", managerToken, json(newUser + ("Email" to "NEW.USER@example.com"))).status.code,
        )
        assertEquals(
            400,
            call(Method.POST, "/v3/users", managerToken, json(newUser + ("Email" to "not-an-email"))).status.code,
        )
        assertEquals(
            400,
            call(Method.POST, "/v3/users", managerToken, json(newUser + ("Email" to "other@example.com") + ("Role" to "Boss"))).status.code,
        )

        val users = okJson(Method.GET, "/v3/users", managerToken)
        assertEquals(4, users.size())
        val saved = users.first { it["Id"].asText() == newUserId }
        assertEquals("new.user@example.com", saved["Email"].asText())

        val newUserToken = token(db.userService.findById(UUID.fromString(newUserId))!!)
        assertEquals(200, call(Method.GET, "/v3/equipment", newUserToken).status.code)
        assertEquals(401, call(Method.POST, "/v3/equipment", newUserToken, payload).status.code)
    }

    @Test
    fun `filters pagination and statistics work on database data`() {
        val monitorUsed =
            createdEquipment(postEquipment(name = "Монитор A", category = "Монитор", price = 1000, user = regular.id))
        val monitorUnused = createdEquipment(postEquipment(name = "Монитор B", category = "Монитор", price = 2000))
        val pc = createdEquipment(postEquipment(name = "Системный блок", category = "ПК", price = 3000))
        val oldMonitor =
            createdEquipment(
                postEquipment(name = "Старый монитор", category = "Монитор", price = 500, guaranteeDate = "2026-01-01"),
            )

        val unused = okJson(Method.GET, "/v3/equipment/unused?page=1&records-per-page=10", adminToken)
        assertEquals(3, unused.size())
        assertTrue(unused.none { it["Id"].asText() == monitorUsed["EquipmentId"].asText() })
        assertTrue(unused.any { it["Id"].asText() == monitorUnused["EquipmentId"].asText() })
        assertTrue(unused.any { it["Id"].asText() == pc["EquipmentId"].asText() })
        assertTrue(unused.any { it["Id"].asText() == oldMonitor["EquipmentId"].asText() })

        val pcOnly =
            okJson(Method.GET, "/v3/equipment/unused?page=1&records-per-page=10&category=ПК", adminToken)
        assertEquals(1, pcOnly.size())
        assertEquals(pc["EquipmentId"].asText(), pcOnly[0]["Id"].asText())

        assertEquals(400, call(Method.GET, "/v3/equipment/unused?category=Смартфон", adminToken).status.code)
        assertEquals(400, call(Method.GET, "/v3/equipment/unused?category=ПК, Монитор", adminToken).status.code)
        assertEquals(400, call(Method.GET, "/v3/equipment?page=0&records-per-page=10", adminToken).status.code)
        assertEquals(400, call(Method.GET, "/v3/equipment?page=1&records-per-page=3", adminToken).status.code)

        val byTime = okJson(Method.GET, "/v3/equipment/by-time?time=2027-01-01T00:00:00", adminToken)
        assertEquals(1, byTime.size())
        assertEquals("Старый монитор", byTime[0]["Equipment"].asText())
        assertEquals("2026-01-01", byTime[0]["GuaranteeDate"].asText())
        assertEquals(400, call(Method.GET, "/v3/equipment/by-time?time=bad", adminToken).status.code)

        val byCategory = okJson(Method.GET, "/v3/equipment/statistics?by-type=category", managerToken)
        val categories = byCategory["StatisticsByCategory"]
        val monitors = categories.first { it["Category"].asText() == "Монитор" }
        assertEquals(3, monitors["Count"].asInt())
        assertEquals(3500.0, monitors["Price"].asDouble(), 0.001)
        assertEquals(1, monitors["CountUsers"].asInt())
        val computers = categories.first { it["Category"].asText() == "ПК" }
        assertEquals(1, computers["Count"].asInt())
        assertEquals(3000.0, computers["Price"].asDouble(), 0.001)
        assertEquals(0, computers["CountUsers"].asInt())

        val byPerson = okJson(Method.GET, "/v3/equipment/statistics?by-type=person", adminToken)
        val person = byPerson["StatisticsByPerson"][0]
        assertEquals(admin.name, person["Person"].asText())
        assertEquals(4, person["Count"].asInt())
        assertEquals(6500.0, person["Price"].asDouble(), 0.001)
        assertEquals(1, person["CountUsers"].asInt())

        assertEquals(400, call(Method.GET, "/v3/equipment/statistics?by-type=bad", adminToken).status.code)
    }

    @Test
    fun `only the author admin can edit a log entry`() {
        val created = createdEquipment(postEquipment())
        val logId = created["LogId"].asText()
        val secondAdmin = db.createUser(name = "Второй Админ", role = "Admin")
        val secondAdminToken = token(secondAdmin)
        val form = "Operation=Уточнение&Text=Исправленная+запись"

        val updated =
            call(Method.PUT, "/v3/log/$logId", adminToken, form, "application/x-www-form-urlencoded")
        assertEquals(204, updated.status.code)
        val log = okJson(Method.GET, "/v3/log/$logId", adminToken)
        assertEquals("Уточнение", log["Operation"].asText())
        assertEquals("Исправленная запись", log["Text"].asText())

        assertEquals(
            401,
            call(Method.PUT, "/v3/log/$logId", secondAdminToken, form, "application/x-www-form-urlencoded").status.code,
        )
        assertEquals(
            401,
            call(Method.PUT, "/v3/log/$logId", regularToken, form, "application/x-www-form-urlencoded").status.code,
        )
        assertEquals(
            400,
            call(Method.PUT, "/v3/log/$logId", adminToken, "Text=Без+операции", "application/x-www-form-urlencoded").status.code,
        )
        assertEquals(
            404,
            call(
                Method.PUT,
                "/v3/log/${UUID.randomUUID()}",
                adminToken,
                form,
                "application/x-www-form-urlencoded",
            ).status.code,
        )
        assertEquals(
            400,
            call(Method.PUT, "/v3/log/not-a-uuid", adminToken, form, "application/x-www-form-urlencoded").status.code,
        )
        assertEquals(404, call(Method.GET, "/v3/log/${UUID.randomUUID()}", adminToken).status.code)
    }

    private val adminToken: String get() = token(admin)
    private val managerToken: String get() = token(manager)
    private val regularToken: String get() = token(regular)

    private fun token(user: User): String = AuthService.generateToken(user.id, user.email, user.role)

    private fun json(value: Any?): String = objectMapper.writeValueAsString(value)

    private fun parseJson(text: String): JsonNode = objectMapper.readTree(text)

    private fun call(
        method: Method,
        path: String,
        token: String? = null,
        body: String? = null,
        contentType: String = "application/json",
    ): Response {
        var request = Request(method, path)
        if (token != null) {
            request = request.header("Authorization", "Bearer $token")
        }
        if (body != null) {
            request = request.header("Content-Type", contentType).body(body)
        }
        return app(request)
    }

    private fun okJson(
        method: Method,
        path: String,
        token: String,
    ): JsonNode {
        val response = call(method, path, token)
        assertEquals(200, response.status.code, response.bodyString())
        return parseJson(response.bodyString())
    }

    private fun postEquipment(
        name: String = "Монитор LG",
        category: String = "Монитор",
        guaranteeDate: String = "2028-01-01",
        price: Number = 5700,
        user: UUID? = null,
    ): String =
        json(
            mapOf(
                "Equipment" to name,
                "Category" to category,
                "GuaranteeDate" to guaranteeDate,
                "Price" to price,
                "Location" to "склад",
                "User" to user?.toString(),
                "Operation" to "Приобретение",
                "Text" to "Новое оборудование",
            ),
        )

    private fun createdEquipment(payload: String): JsonNode {
        val response = call(Method.POST, "/v3/equipment", adminToken, payload)
        assertEquals(201, response.status.code, response.bodyString())
        return parseJson(response.bodyString())
    }

    private companion object {
        const val SECRET = "application-api-test-secret"
    }
}
