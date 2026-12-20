package db.config

import java.io.File

data class DatabaseConfig(
    val host: String,
    val port: Int,
    val database: String,
    val appUser: String,
    val appPassword: String,
    val migratorUser: String,
    val migratorPassword: String,
    val maxPoolSize: Int = 10,
) {
    val jdbcUrl: String
        get() = "jdbc:mariadb://$host:$port/$database"

    companion object {
        fun fromEnv(env: Map<String, String> = loadEnvironment()): DatabaseConfig =
            create(env, env["DB_NAME"] ?: "app_export", requireTestSuffix = false)

        fun forTest(env: Map<String, String> = loadEnvironment()): DatabaseConfig {
            val testDatabase = env["DB_TEST_NAME"] ?: "app_export_test"
            return create(env, testDatabase, requireTestSuffix = true)
        }

        private fun create(
            env: Map<String, String>,
            database: String,
            requireTestSuffix: Boolean,
        ): DatabaseConfig {
            val appPassword =
                env["DB_APP_PASSWORD"]
                    ?: error("Environment variable DB_APP_PASSWORD is not set")
            val migratorPassword =
                env["DB_MIGRATOR_PASSWORD"]
                    ?: error("Environment variable DB_MIGRATOR_PASSWORD is not set")
            if (requireTestSuffix) {
                require(database.endsWith("_test")) {
                    "Test database name must end with '_test', got '$database'"
                }
            }
            val port =
                (env["DB_PORT"] ?: "3306").toIntOrNull()
                    ?: error("DB_PORT must be an integer")
            val poolSize =
                (env["DB_POOL_SIZE"] ?: "10").toIntOrNull()
                    ?: error("DB_POOL_SIZE must be an integer")
            return DatabaseConfig(
                host = env["DB_HOST"] ?: "localhost",
                port = port,
                database = database,
                appUser = env["DB_APP_USER"] ?: "app_export_runtime",
                appPassword = appPassword,
                migratorUser = env["DB_MIGRATOR_USER"] ?: "app_export_migrator",
                migratorPassword = migratorPassword,
                maxPoolSize = poolSize,
            )
        }
    }
}

/**
 * Reads key-value pairs from a local `.env` file. Real environment variables
 * take precedence over the file, so the same configuration works in CI and locally.
 */
fun loadEnvironment(envFile: File = File(".env")): Map<String, String> {
    val result = mutableMapOf<String, String>()
    if (envFile.isFile) {
        envFile.readLines(Charsets.UTF_8).forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) {
                return@forEach
            }
            val normalized =
                if (line.startsWith("export ")) {
                    line.removePrefix("export ").trim()
                } else {
                    line
                }
            val separator = normalized.indexOf('=')
            if (separator <= 0) {
                return@forEach
            }
            val key = normalized.substring(0, separator).trim()
            var value = normalized.substring(separator + 1).trim()
            val quoted =
                value.length >= 2 &&
                    (
                        (value.startsWith("\"") && value.endsWith("\"")) ||
                            (value.startsWith("'") && value.endsWith("'"))
                    )
            if (quoted) {
                value = value.substring(1, value.length - 1)
            }
            result[key] = value
        }
    }
    result.putAll(System.getenv())
    return result
}
