package db

import db.config.DatabaseConfig
import db.repository.EquipmentRepository
import db.repository.LogRepository
import db.repository.UserRepository
import db.service.EquipmentService
import db.service.LogService
import db.service.StatisticsService
import db.service.UserService

/**
 * Entry point of the database module. Create one instance per application and
 * share it between threads; every operation borrows a connection from the pool.
 */
class DbModule private constructor(
    val config: DatabaseConfig,
    internal val database: Database,
) : AutoCloseable {
    val users: UserRepository = UserRepository(database)
    val equipment: EquipmentRepository = EquipmentRepository(database)
    val logs: LogRepository = LogRepository(database)

    val userService: UserService = UserService(database, users)
    val equipmentService: EquipmentService = EquipmentService(database, equipment, logs)
    val logService: LogService = LogService(database, logs)
    val statisticsService: StatisticsService = StatisticsService(database)

    override fun close() {
        database.close()
    }

    companion object {
        /**
         * Runs Flyway migrations with the migrator account and opens the
         * application connection pool with the restricted runtime account.
         */
        fun connect(
            config: DatabaseConfig = DatabaseConfig.fromEnv(),
            migrate: Boolean = true,
        ): DbModule {
            if (migrate) {
                DatabaseMigrator.migrate(config)
            }
            val dataSource =
                createDataSource(
                    config = config,
                    user = config.appUser,
                    password = config.appPassword,
                    poolName = "app-export-pool",
                )
            return DbModule(config, Database(dataSource))
        }
    }
}
