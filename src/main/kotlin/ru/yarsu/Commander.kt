package ru.yarsu

import com.beust.jcommander.JCommander
import com.fasterxml.jackson.core.JsonEncoding
import com.fasterxml.jackson.core.JsonFactoryBuilder
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter
import java.io.ByteArrayOutputStream
import java.util.UUID.fromString

val webArgs = WebArgs()

val commander: JCommander =
    JCommander
        .newBuilder()
        .addObject(webArgs)
        .build()

fun equipmentListJsonArray(
    items: List<Equipment>,
    isUsedFlag: Boolean = true,
    guaranteeDateFlag: Boolean = false,
): String {
    val factory = JsonFactoryBuilder().build()
    val outputStream = ByteArrayOutputStream()
    val generator = factory.createGenerator(outputStream, JsonEncoding.UTF8)
    generator.prettyPrinter = DefaultPrettyPrinter()

    generator.use { pr ->
        pr.writeStartArray()
        items.forEach { equip ->
            pr.writeStartObject()
            pr.writeStringField("Id", equip.id.toString())
            pr.writeStringField("Equipment", equip.equipment)
            if (guaranteeDateFlag) {
                pr.writeStringField("GuaranteeDate", equip.guaranteeDate.toString())
            }
            if (isUsedFlag) {
                pr.writeBooleanField("IsUsed", equip.isUsed)
            }
            pr.writeEndObject()
        }
        pr.writeEndArray()
    }
    return outputStream.toString()
}

fun equipmentByIdJsonStr(
    equipment: Equipment,
    logs: List<LogEntry>,
    userList: List<User>,
): String {
    val factory = JsonFactoryBuilder().build()
    val outputStream = ByteArrayOutputStream()
    val generator = factory.createGenerator(outputStream, JsonEncoding.UTF8)
    generator.prettyPrinter = DefaultPrettyPrinter()

    generator.use { pr ->
        pr.writeStartObject()
        pr.writeStringField("Id", equipment.id.toString())
        pr.writeStringField("Equipment", equipment.equipment)
        pr.writeStringField("Category", equipment.category)
        pr.writeStringField("GuaranteeDate", equipment.guaranteeDate.toString())
        pr.writeBooleanField("IsUsed", equipment.isUsed)
        pr.writeNumberField("Price", equipment.price)
        pr.writeStringField("Location", equipment.location)
        pr.writeStringField("ResponsiblePerson", equipment.responsiblePerson.toString())
        pr.writeStringField("ResponsiblePersonName", getUserName(userList, equipment.responsiblePerson))
        pr.writeStringField("User", equipment.user?.toString())
        pr.writeStringField("UserName", getUserName(userList, equipment.user))

        pr.writeFieldName("Log")
        pr.writeStartArray()
        logs.forEach { log ->
            pr.writeStartObject()
            pr.writeStringField("id", log.id.toString())
            pr.writeStringField("responsiblePerson", log.responsiblePerson.toString())
            pr.writeStringField("operation", log.operation)
            pr.writeStringField("text", log.text)
            pr.writeStringField("logDateTime", log.logDateTime.toString())
            pr.writeEndObject()
        }
        pr.writeEndArray()

        pr.writeEndObject()
    }
    return outputStream.toString()
}

fun statListJsonArray(
    list: List<Stat>,
    userList: List<User>,
    mode: String,
): String {
    val factory = JsonFactoryBuilder().build()
    val outputStream = ByteArrayOutputStream()
    val generator = factory.createGenerator(outputStream, JsonEncoding.UTF8)
    generator.prettyPrinter = DefaultPrettyPrinter()

    generator.use { pr ->
        pr.writeStartObject()
        if (mode.equals("category")) pr.writeFieldName("StatisticsByCategory")
        if (mode.equals("person")) pr.writeFieldName("StatisticsByPerson")
        pr.writeStartArray()
        list.forEach { stat ->
            pr.writeStartObject()
            if (mode.equals("category")) {
                pr.writeStringField("Category", stat.category)
            } else if (mode.equals("person")) {
                pr.writeStringField("Person", getUserName(userList, stat.responsiblePerson))
            }
            pr.writeNumberField("Count", stat.count)
            pr.writeNumberField("Price", stat.price)
            pr.writeNumberField("CountUsers", stat.users)
            pr.writeEndObject()
        }
        pr.writeEndArray()
        pr.writeEndObject()
    }
    return outputStream.toString()
}

fun logByIdJsonStr(
    log: LogEntry,
    userList: List<User>,
): String {
    val factory = JsonFactoryBuilder().build()
    val outputStream = ByteArrayOutputStream()
    val generator = factory.createGenerator(outputStream, JsonEncoding.UTF8)
    generator.prettyPrinter = DefaultPrettyPrinter()

    generator.use { pr ->
        pr.writeStartObject()
        pr.writeStringField("Id", log.id.toString())
        pr.writeStringField("Equipment", log.equipment.toString())
        pr.writeStringField("ResponsiblePerson", log.responsiblePerson.toString())
        pr.writeStringField("Operation", log.operation)
        pr.writeStringField("Text", log.text)
        pr.writeStringField("LogDateTime", log.logDateTime.toString())
        pr.writeEndObject()
    }
    return outputStream.toString()
}

fun usersListJsonArray(usersList: List<User>): String {
    val factory = JsonFactoryBuilder().build()
    val outputStream = ByteArrayOutputStream()
    val generator = factory.createGenerator(outputStream, JsonEncoding.UTF8)
    generator.prettyPrinter = DefaultPrettyPrinter()
    generator.use { pr ->
        pr.writeStartArray()
        usersList.forEach { user ->
            pr.writeStartObject()
            pr.writeStringField("Id", user.id.toString())
            pr.writeStringField("Name", user.name)
            pr.writeStringField("RegistrationDateTime", user.registrationDateTime.toString())
            pr.writeStringField("Email", user.email)
            pr.writeStringField("Position", user.position)
            pr.writeEndObject()
        }
        pr.writeEndArray()
    }
    return outputStream.toString()
}
