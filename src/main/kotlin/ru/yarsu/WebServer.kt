package ru.yarsu

import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import java.util.UUID

fun createApp(
    equipmentList: MutableList<Equipment>,
    logList: MutableList<LogEntry>,
    userList: MutableList<User>,
): HttpHandler =
    routes(
        "/ping" bind Method.GET to { _: Request ->
            Response(Status.OK).body("""{"status": "ok"}""")
        },
        "/v3/equipment" bind Method.GET to { request ->
            handleGetEquipment(request, equipmentList, userList)
        },
        "/v3/equipment/unused" bind Method.GET to { request ->
            handleGetUnusedEquipment(request, equipmentList, userList)
        },
        "/v3/equipment/by-time" bind Method.GET to { request ->
            handleGetEquipmentToReplace(request, equipmentList, userList)
        },
        "/v3/equipment/statistics" bind Method.GET to { request ->
            handleGetStatistic(request, equipmentList, userList)
        },
        "/v3/users" bind Method.GET to { request ->
            handleGetUsers(request, userList)
        },
        "/v3/equipment/{equipment-id}" bind Method.GET to { request ->
            handleGetEquipmentById(request, equipmentList, logList, userList)
        },
        "/v3/log/{log-id}" bind Method.GET to { request ->
            handleGetLogById(request, logList, userList)
        },
        // other requests
        "/v3/equipment" bind Method.POST to { request ->
            handlePostEquipment(request, equipmentList, logList, userList)
        },
        "/v3/equipment/{equipment-id}" bind Method.PATCH to { request ->
            handlePatchEquipment(request, equipmentList, logList, userList)
        },
        "/v3/equipment/{equipment-id}" bind Method.DELETE to { request ->
            handleDeleteEquipment(request, equipmentList, logList, userList)
        },
        "/v3/log/{log-id}" bind Method.PUT to { request ->
            handlePutLog(request, logList, userList)
        },
        "/v3/users" bind Method.POST to { request ->
            handlePostUser(request, userList)
        },
        "/v3/dev/token" bind Method.GET to { request: Request ->
            val userId = UUID.fromString("de42a00f-7f43-4d10-808d-bee47fdeef51")
            val user = userList.find { it.id == userId }
            if (user == null) {
                Response(Status.NOT_FOUND).body("User not found")
            } else {
                val token = AuthService.generateToken(user.id, user.email, user.role)
                Response(Status.OK).body(token)
            }
        },
    )

fun startServer(
    port: Int,
    equipmentList: MutableList<Equipment>,
    logList: MutableList<LogEntry>,
    userList: MutableList<User>,
) {
    val app = createApp(equipmentList, logList, userList)
    val rawTest =
        """
        GET /v3/equipment?page=1&records-per-page=2 HTTP/1.1
        Authorization: Bearer [токен]
        
        """.trimIndent()

    // HttpExecutor.executeRawRequest(app, rawTest)
    val server = app.asServer(SunHttp(port)).start()
    // println("Server started on http://localhost:$port")
}
