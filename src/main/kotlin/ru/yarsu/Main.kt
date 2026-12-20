package ru.yarsu

import sun.misc.Signal
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    try {
        commander.parse(*args)
        val equipmentFile = webArgs.filePath
        val logFile = webArgs.logFile
        val userFile = webArgs.usersFile
        val port = webArgs.port
        val secret = webArgs.secret

        if (equipmentFile == null) {
            throw Exception("missing --equipment-file")
        }

        if (logFile == null) {
            throw Exception("missing --log-file")
        }

        if (userFile == null) {
            throw Exception("missing --users-file")
        }

        if (secret == null) {
            throw Exception("missing --secret")
        }

        AuthService.initialize(secret)

        val equipmentFileObj = java.io.File(equipmentFile)
        if (!equipmentFileObj.exists()) {
            throw Exception("file not found «$equipmentFile»")
        }

        val userList = readUserData(userFile)
        val logList = readLogData(logFile)
        val equipmentList = readEquipmentData(equipmentFile)

        FileStorage.initialize(equipmentFile, logFile, equipmentList, logList)

        // file connection check
        val personsUuids = mutableListOf<UUID>()
        for (log in logList) {
            personsUuids.add(log.responsiblePerson)
        }
        for (equipment in equipmentList) {
            personsUuids.add(equipment.responsiblePerson)
            if (equipment.user != null) {
                personsUuids.add(equipment.user)
            }
        }
        val userIds = userList.map { it.id }.toSet()
        val missingIds = personsUuids.filter { it !in userIds }
        if (missingIds.isNotEmpty()) {
            throw Exception("Найдены ссылки на несуществующих пользователей: $missingIds")
        }

        // starting server
        if (port == null) {
            throw Exception("missing --port")
        }

        startServer(port, equipmentList, logList, userList)

        Runtime.getRuntime().addShutdownHook(
            Thread {
                FileStorage.saveAll()
            }.apply {
                name = "ShutdownSaver"
            },
        )

        Thread.currentThread().join()
    } catch (ex: Exception) {
        println("ERROR: ${ex.message}")
        System.err.println(ex.message)
        exitProcess(1)
    }
}

// run --args='--equipment-file="D:\домашка\dz_po_kotlin\Application-Export\data\equipment.csv" --log-file="D:\домашка\dz_po_kotlin\Application-Export\data\log.csv" --users-file="D:\домашка\dz_po_kotlin\Application-Export\data\users.csv" --port=9000 --secret=AbObA'
