package ru.yarsu

import db.DbModule
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import java.util.UUID

private val DEFAULT_DEV_USER_ID = UUID.fromString("de42a00f-7f43-4d10-808d-bee47fdeef51")

fun createApp(db: DbModule): HttpHandler =
    routes(
        "/ping" bind Method.GET to { _: Request ->
            Response(Status.OK).body("""{"status": "ok"}""")
        },
        "/v3/equipment" bind Method.GET to { request ->
            handleGetEquipment(request, db)
        },
        "/v3/equipment/unused" bind Method.GET to { request ->
            handleGetUnusedEquipment(request, db)
        },
        "/v3/equipment/by-time" bind Method.GET to { request ->
            handleGetEquipmentToReplace(request, db)
        },
        "/v3/equipment/statistics" bind Method.GET to { request ->
            handleGetStatistic(request, db)
        },
        "/v3/users" bind Method.GET to { request ->
            handleGetUsers(request, db)
        },
        "/v3/equipment/{equipment-id}" bind Method.GET to { request ->
            handleGetEquipmentById(request, db)
        },
        "/v3/log/{log-id}" bind Method.GET to { request ->
            handleGetLogById(request, db)
        },
        // other requests
        "/v3/equipment" bind Method.POST to { request ->
            handlePostEquipment(request, db)
        },
        "/v3/equipment/{equipment-id}" bind Method.PATCH to { request ->
            handlePatchEquipment(request, db)
        },
        "/v3/equipment/{equipment-id}" bind Method.DELETE to { request ->
            handleDeleteEquipment(request, db)
        },
        "/v3/log/{log-id}" bind Method.PUT to { request ->
            handlePutLog(request, db)
        },
        "/v3/users" bind Method.POST to { request ->
            handlePostUser(request, db)
        },
        "/v3/dev/token" bind Method.GET to { request: Request ->
            val requestedId = request.query("user-id")
            val userId =
                if (requestedId.isNullOrBlank()) {
                    DEFAULT_DEV_USER_ID
                } else {
                    runCatching { UUID.fromString(requestedId) }.getOrNull()
                }
            if (userId == null) {
                Response(Status.BAD_REQUEST).body("Invalid user-id")
            } else {
                val user = db.userService.findById(userId)
                if (user == null) {
                    Response(Status.NOT_FOUND).body("User not found")
                } else {
                    val token = AuthService.generateToken(user.id, user.email, user.role)
                    Response(Status.OK).body(token)
                }
            }
        },
    )

fun startServer(
    port: Int,
    db: DbModule,
): Http4kServer = createApp(db).asServer(SunHttp(port)).start()
