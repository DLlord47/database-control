package ru.yarsu

import db.model.CategoryStatistic
import db.model.PersonStatistic
import db.model.Equipment as DbEquipment
import db.model.LogEntry as DbLogEntry
import db.model.User as DbUser

/**
 * Adapters between the database models (`db.model`) and the JSON-facing
 * models of the HTTP layer (`ru.yarsu`). Timestamps are stored in UTC in
 * MariaDB and exposed in the API in the same wall-clock format as before.
 */
fun DbUser.toApiUser(): User =
    User(
        id = id,
        name = name,
        registrationDateTime = registrationDateTime.toLocalDateTime(),
        email = email,
        position = position,
        role = role,
    )

fun DbEquipment.toApiEquipment(): Equipment =
    Equipment(
        id = id,
        equipment = equipment,
        category = category,
        guaranteeDate = guaranteeDate,
        isUsed = isUsed,
        price = price.toDouble(),
        location = location,
        responsiblePerson = responsiblePerson,
        user = user,
    )

fun DbLogEntry.toApiLog(): LogEntry =
    LogEntry(
        id = id,
        equipment = equipment,
        responsiblePerson = responsiblePerson,
        operation = operation,
        text = text,
        logDateTime = logDateTime.toLocalDateTime(),
    )

fun CategoryStatistic.toApiStat(): Stat =
    Stat(
        category = category,
        count = count,
        price = totalPrice.toDouble(),
        users = usersCount,
    )

fun PersonStatistic.toApiStat(): Stat =
    Stat(
        responsiblePerson = responsiblePerson.toString(),
        responsiblePersonName = responsiblePersonName,
        count = count,
        price = totalPrice.toDouble(),
        users = usersCount,
    )
