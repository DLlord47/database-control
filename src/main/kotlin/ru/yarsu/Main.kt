package ru.yarsu

import db.DbModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    try {
        commander.parse(*args)
        val port = webArgs.port ?: throw Exception("missing --port")
        val secret = webArgs.secret ?: throw Exception("missing --secret")

        AuthService.initialize(secret)

        DbModule.connect().use { db ->
            CsvImporter.importIfEmpty(
                db = db,
                usersFile = webArgs.usersFile,
                equipmentFile = webArgs.filePath,
                logFile = webArgs.logFile,
            )

            if (db.userService.listSorted().isEmpty()) {
                throw Exception(
                    "Database is empty: pass --users-file=<path> (and optionally " +
                        "--equipment-file=<path> --log-file=<path>) to import CSV data",
                )
            }

            val server = startServer(port, db)
            val closed = AtomicBoolean(false)
            val close = {
                if (closed.compareAndSet(false, true)) {
                    runCatching { server.stop() }
                    runCatching { db.close() }
                }
            }
            Runtime.getRuntime().addShutdownHook(Thread({ close() }, "ShutdownHook"))

            println("Server started on http://localhost:$port")
            Thread.currentThread().join()
        }
    } catch (ex: Exception) {
        println("ERROR: ${ex.message}")
        System.err.println(ex.message)
        exitProcess(1)
    }
}

// Run with the sample CSV data on first start (imported into the database once):
// ./gradlew run --args="--users-file=data/users.csv --equipment-file=data/equipment.csv --log-file=data/log.csv --port=9000 --secret=AbObA"
