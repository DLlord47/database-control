package ru.yarsu

import com.github.doyaaaaaken.kotlincsv.dsl.csvReader
import ru.yarsu.User
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.UUID.fromString

private val LOG_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

fun parseLogDateTime(text: String): LocalDateTime = LocalDateTime.parse(text.replace(' ', 'T'), DateTimeFormatter.ISO_LOCAL_DATE_TIME)

data class Equipment(
    val id: UUID,
    val equipment: String,
    val category: String,
    val guaranteeDate: LocalDate,
    val isUsed: Boolean,
    val price: Double,
    val location: String,
    val responsiblePerson: UUID,
    val user: UUID? = null,
)

data class LogEntry(
    val id: UUID,
    val equipment: UUID,
    val responsiblePerson: UUID,
    val operation: String,
    val text: String,
    val logDateTime: LocalDateTime,
)

data class User(
    val id: UUID,
    val name: String,
    val registrationDateTime: LocalDateTime,
    val email: String,
    val position: String,
    val role: String,
)

data class Stat(
    val category: String? = null,
    val responsiblePerson: String? = null,
    val responsiblePersonName: String? = null,
    val count: Int,
    val price: Double,
    val users: Int,
)

// reading
fun readEquipmentData(filePath: String?): MutableList<Equipment> =
    readEquipmentFileByPath(
        filePath ?: error("Имя файла оборудования не указано или указано некорректно"),
    )

fun readLogData(filePath: String?): MutableList<LogEntry> =
    readLogFileByPath(
        filePath ?: error("Имя файла логов не указано или указано некорректно"),
    )

fun readUserData(filePath: String?): MutableList<User> =
    readUsersFileByPath(
        filePath ?: error("Имя файла работников не указано или указано некорректно"),
    )

// conversion
fun readFileByPath(path: String): List<List<String>> {
    val file = File(path)
    if (!file.exists()) {
        throw IOException("File not found: $path")
    }
    val rows: List<List<String>> =
        csvReader {
            charset = "UTF-8"
        }.readAll(file)
    return rows
}

fun readEquipmentFileByPath(path: String): MutableList<Equipment> {
    val rows = readFileByPath(path)

    if (rows.isEmpty()) return mutableListOf()
    return rows.drop(1).map { row -> listToEquipment(row) }.toMutableList()
}

fun listToEquipment(row: List<String>): Equipment {
    val userUuid =
        row.getOrNull(8)?.takeIf { it.isNotBlank() }?.let {
            fromString(it)
        }

    return Equipment(
        id = fromString(row[0]),
        equipment = row[1],
        category = row[2],
        guaranteeDate = LocalDate.parse(row[3]),
        isUsed = row[4].toBoolean(),
        price = row[5].toDouble(),
        location = row[6],
        responsiblePerson = fromString(row[7]),
        user = userUuid,
    )
}

fun readLogFileByPath(path: String): MutableList<LogEntry> {
    val rows = readFileByPath(path)

    if (rows.isEmpty()) return mutableListOf()
    return rows.drop(1).map { row -> listToLogEntry(row) }.toMutableList()
}

fun listToLogEntry(row: List<String>): LogEntry =
    LogEntry(
        id = fromString(row[0]),
        equipment = fromString(row[1]),
        responsiblePerson = fromString(row[2]),
        operation = row[3],
        text = row[4],
        logDateTime = LocalDateTime.parse(row[5]),
    )

fun readUsersFileByPath(path: String): MutableList<User> {
    val rows = readFileByPath(path)

    if (rows.isEmpty()) return mutableListOf()
    return rows.drop(1).map { row -> listToUser(row) }.toMutableList()
}

fun listToUser(row: List<String>): User =
    User(
        id = fromString(row[0]),
        name = row[1],
        registrationDateTime = LocalDateTime.parse(row[2]),
        email = row[3],
        position = row[4],
        role = row[5],
    )

fun statList(
    list: List<Equipment>,
    userList: List<User>,
    mode: String,
): List<Stat> {
    val res = mutableListOf<Stat>()

    if (mode.equals("category")) {
        val count = mutableMapOf<String, Int>()
        val price = mutableMapOf<String, Double>()
        val usersSet = mutableMapOf<String, MutableSet<UUID>>() // ← множество уникальных пользователей

        for (item in list) {
            count[item.category] = count.getOrDefault(item.category, 0) + 1
            price[item.category] = price.getOrDefault(item.category, 0.0) + item.price

            if (item.isUsed && item.user != null) {
                usersSet.getOrPut(item.category) { mutableSetOf() }.add(item.user)
            }
        }

        for (key in count.keys) {
            res.add(
                Stat(
                    category = key,
                    count = count[key] ?: 0,
                    price = price[key] ?: 0.0,
                    users = usersSet[key]?.size ?: 0,
                ),
            )
        }
        return res
    }
    if (mode.equals("person")) {
        val count = mutableMapOf<UUID, Int>()
        val price = mutableMapOf<UUID, Double>()
        val usersSet = mutableMapOf<UUID, MutableSet<UUID>>()
        for (item in list) {
            count[item.responsiblePerson] = count.getOrDefault(item.responsiblePerson, 0) + 1
            price[item.responsiblePerson] = price.getOrDefault(item.responsiblePerson, 0.0) + item.price
            if (item.isUsed && item.user != null) {
                usersSet.getOrPut(item.responsiblePerson) { mutableSetOf() }.add(item.user)
            }
        }
        for (key in count.keys) {
            res.add(
                Stat(
                    responsiblePerson = key.toString(),
                    responsiblePersonName = getUserName(userList, key),
                    count = count[key].takeIf { it != null } ?: 0,
                    price = price[key].takeIf { it != null } ?: 0.0,
                    users = usersSet[key]?.size ?: 0,
                ),
            )
        }
        return res
    }
    throw Exception("Type of mode $mode not supported")
}

// processing of lists
fun sortEquipment(equipmentList: List<Equipment>): List<Equipment> =
    equipmentList.sortedWith(
        compareBy<Equipment> { it.category }.thenBy { it.id },
    )

fun sortStatistic(
    statList: List<Stat>,
    mode: String,
): List<Stat> =
    if (mode.equals("category")) {
        statList.sortedWith(
            compareBy<Stat> { it.category },
        )
    } else if (mode.equals("person")) {
        statList.sortedWith(
            compareBy<Stat> { it.responsiblePersonName },
        )
    } else {
        throw Exception("Type of mode $mode not supported")
    }

fun sortUsers(userList: List<User>): List<User> =
    userList.sortedWith(
        compareBy<User> { it.name }.thenBy { it.id },
    )

fun getUserName(
    users: List<User>,
    uuid: UUID?,
): String? {
    if (uuid == null) return null
    val user = users.find { it.id == uuid }
    return user?.name
}

fun getUserName(
    users: List<User>,
    uuid: String?,
): String? {
    if (uuid == null) return null
    val user = users.find { it.id.toString() == uuid }
    return user?.name
}
