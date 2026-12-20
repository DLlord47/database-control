package db.demo

import db.DbModule
import db.model.CreateEquipmentCommand
import db.model.PatchEquipmentCommand
import db.model.RegisterUserCommand
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/**
 * Small end-to-end demonstration of the database module. It connects to the
 * main database (running pending Flyway migrations if needed), creates demo
 * users and equipment, patches it, writes it off and prints statistics.
 *
 * Run with: ./gradlew runDbDemo
 */
fun main() {
    DbModule.connect().use { db ->
        println("Connected to ${db.config.jdbcUrl}")
        val suffix = UUID.randomUUID().toString().take(8)

        val admin =
            db.userService.register(
                RegisterUserCommand(
                    name = "Демо Администратор $suffix",
                    email = "demo-admin-$suffix@example.com",
                    position = "Администратор",
                    role = "Admin",
                ),
            )
        val user =
            db.userService.register(
                RegisterUserCommand(
                    name = "Демо Пользователь $suffix",
                    email = "demo-user-$suffix@example.com",
                    position = "Инженер",
                    role = "User",
                ),
            )
        println("Created users: ${admin.name}, ${user.name}")

        val created =
            db.equipmentService.create(
                CreateEquipmentCommand(
                    equipment = "Демо-ноутбук $suffix",
                    category = "ПК",
                    guaranteeDate = LocalDate.of(2028, 1, 1),
                    price = BigDecimal("75000.00"),
                    location = "склад",
                    responsiblePerson = admin.id,
                    user = null,
                    operation = "Приобретение",
                    text = "Создано демо-скриптом",
                ),
            )
        println("Created equipment ${created.equipmentId} and log ${created.logId}")

        val patched =
            db.equipmentService.patch(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                command =
                    PatchEquipmentCommand(
                        location = "офис, кабинет № 15",
                        user = user.id,
                        operation = "Передача",
                        text = "Выдано сотруднику",
                    ),
            )
        println("Patched equipment, log ${patched?.logId}")

        val details = db.equipmentService.getDetails(created.equipmentId)
        println(
            "Equipment status: ${details?.equipment?.status}, " +
                "isUsed=${details?.equipment?.isUsed}, logs=${details?.logs?.size}",
        )
        details?.logs?.forEach { log ->
            println("  [${log.logDateTime}] ${log.operation}: ${log.text}")
        }

        val writeOff =
            db.equipmentService.writeOff(
                equipmentId = created.equipmentId,
                actorId = admin.id,
                operation = "Списание: ${details?.equipment?.equipment}",
                text = "Демонстрационное списание",
            )
        println("Written off, log ${writeOff.logId}")

        println("Active equipment on first page: ${db.equipmentService.listPage(1, 5).size}")
        println(
            "Statistics by category: " +
                db.statisticsService.byCategory().joinToString {
                    "${it.category}: count=${it.count}, total=${it.totalPrice}, users=${it.usersCount}"
                },
        )
        println(
            "Statistics by person: " +
                db.statisticsService.byPerson().joinToString {
                    "${it.responsiblePersonName}: count=${it.count}, total=${it.totalPrice}, users=${it.usersCount}"
                },
        )
    }
}
