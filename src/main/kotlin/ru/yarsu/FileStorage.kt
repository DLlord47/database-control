package ru.yarsu

import com.github.doyaaaaaken.kotlincsv.dsl.csvWriter
import java.io.File

object FileStorage {
    private var equipmentFilePath: String? = null
    private var logFilePath: String? = null
    private var equipmentListRef: MutableList<Equipment>? = null
    private var logListRef: MutableList<LogEntry>? = null

    fun initialize(
        equipmentPath: String,
        logPath: String,
        equipmentList: MutableList<Equipment>,
        logList: MutableList<LogEntry>,
    ) {
        equipmentFilePath = equipmentPath
        logFilePath = logPath
        equipmentListRef = equipmentList
        logListRef = logList
    }

    fun saveEquipment() {
        val list = equipmentListRef ?: return
        val path = equipmentFilePath ?: return
        val file = File(path)

        csvWriter().open(file) {
            writeRow(
                "Id",
                "Equipment",
                "Category",
                "GuaranteeDate",
                "IsUsed",
                "Price",
                "Location",
                "ResponsiblePerson",
                "User",
            )

            list.forEach { equip ->
                writeRow(
                    equip.id.toString(),
                    equip.equipment,
                    equip.category,
                    equip.guaranteeDate.toString(),
                    equip.isUsed.toString(),
                    equip.price.toString(),
                    equip.location,
                    equip.responsiblePerson.toString(),
                    equip.user?.toString() ?: "",
                )
            }
        }
        println("Saved ${list.size} equipment entries")
    }

    fun saveLogs() {
        val list = logListRef ?: return
        val path = logFilePath ?: return
        val file = File(path)

        csvWriter().open(file) {
            writeRow("Id", "Equipment", "ResponsiblePerson", "Operation", "Text", "LogDateTime")

            list.forEach { log ->
                writeRow(
                    log.id.toString(),
                    log.equipment.toString(),
                    log.responsiblePerson.toString(),
                    log.operation,
                    log.text,
                    log.logDateTime.toString(),
                )
            }
        }
        println("Saved ${list.size} log entries")
    }

    fun saveAll() {
        println("Saving...")
        saveEquipment()
        saveLogs()
        println("Saved!")
    }

    fun registerShutdownHook() {
        println("Waiting for shutdown hook...")
        Runtime.getRuntime().addShutdownHook(
            Thread {
                println("Shutting down...")
                saveAll()
            },
        )
    }
}
