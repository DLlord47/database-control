package db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import db.config.DatabaseConfig
import db.exception.DataIntegrityException
import db.exception.DatabaseOperationException
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.sql.SQLException

internal fun createDataSource(
    config: DatabaseConfig,
    user: String,
    password: String,
    poolName: String,
    maxPoolSize: Int = config.maxPoolSize,
): HikariDataSource {
    val hikariConfig =
        HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            username = user
            this.password = password
            this.poolName = poolName
            this.maximumPoolSize = maxPoolSize
            minimumIdle = 1
            connectionTimeout = 10_000
            validationTimeout = 5_000
            isAutoCommit = true
            transactionIsolation = "TRANSACTION_READ_COMMITTED"
            // All TIMESTAMP values are stored in UTC; convert on the client side.
            connectionInitSql = "SET time_zone = '+00:00'"
        }
    return HikariDataSource(hikariConfig)
}

/**
 * Thread-safe access point to the connection pool. Every call borrows its own
 * connection, so instances of repositories and services are stateless and can
 * be shared between threads.
 */
class Database internal constructor(
    private val dataSource: HikariDataSource,
) : AutoCloseable {
    fun <T> read(block: (Connection) -> T): T = dataSource.connection.use(block)

    /**
     * Runs [block] inside a single transaction. The transaction is committed if
     * the block returns normally and rolled back if it throws.
     */
    fun <T> transaction(block: (Connection) -> T): T =
        dataSource.connection.use { connection ->
            val previousAutoCommit = connection.autoCommit
            connection.autoCommit = false
            try {
                val result = block(connection)
                connection.commit()
                result
            } catch (error: Throwable) {
                try {
                    connection.rollback()
                } catch (rollbackError: SQLException) {
                    error.addSuppressed(rollbackError)
                }
                throw error
            } finally {
                try {
                    connection.autoCommit = previousAutoCommit
                } catch (_: SQLException) {
                    // The connection is being closed anyway.
                }
            }
        }

    override fun close() {
        dataSource.close()
    }
}

object DatabaseMigrator {
    private const val MIGRATION_LOCATIONS = "classpath:db/migration"

    fun migrate(config: DatabaseConfig): Int = flyway(config).migrate().migrationsExecuted

    fun migrateTo(
        config: DatabaseConfig,
        target: String,
    ): Int = flyway(config, target = target).migrate().migrationsExecuted

    fun cleanTestDatabase(config: DatabaseConfig) {
        requireTestDatabase(config)
        flyway(config, cleanDisabled = false).clean()
    }

    fun cleanAndMigrateForTest(config: DatabaseConfig): Int {
        requireTestDatabase(config)
        val flyway = flyway(config, cleanDisabled = false)
        flyway.clean()
        return flyway.migrate().migrationsExecuted
    }

    private fun flyway(
        config: DatabaseConfig,
        cleanDisabled: Boolean = true,
        target: String? = null,
    ): Flyway {
        val configuration =
            Flyway
                .configure()
                .dataSource(config.jdbcUrl, config.migratorUser, config.migratorPassword)
                .locations(MIGRATION_LOCATIONS)
                .cleanDisabled(cleanDisabled)
                .initSql("SET time_zone = '+00:00'")
        if (target != null) {
            configuration.target(target)
        }
        return configuration.load()
    }

    private fun requireTestDatabase(config: DatabaseConfig) {
        require(config.database.endsWith("_test")) {
            "Refusing to clean non-test database '${config.database}'"
        }
    }
}

internal fun mapSqlException(error: SQLException): RuntimeException {
    val sqlState = error.sqlState.orEmpty()
    val integrityViolation =
        sqlState.startsWith("23") ||
            sqlState == "22003" ||
            error.errorCode == 1062 ||
            error.errorCode == 1264 ||
            error.errorCode == 1451 ||
            error.errorCode == 1452 ||
            error.errorCode == 4025 ||
            error.errorCode == 3819
    return if (integrityViolation) {
        DataIntegrityException(error.message ?: "Data integrity violation", error)
    } else {
        DatabaseOperationException(error.message ?: "Database operation failed", error)
    }
}

internal inline fun <T> translateSql(block: () -> T): T =
    try {
        block()
    } catch (error: SQLException) {
        throw mapSqlException(error)
    }

internal fun SQLException.isDuplicateKey(): Boolean = errorCode == 1062
