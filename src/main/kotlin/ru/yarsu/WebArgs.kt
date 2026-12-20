package ru.yarsu

import com.beust.jcommander.Parameter
import com.beust.jcommander.Parameters

@Parameters(separators = "=")
class WebArgs {
    @Parameter(names = ["--equipment-file"], description = "File path", required = true)
    var filePath: String? = null

    @Parameter(names = ["--log-file"], description = "File path to log CSV", required = true)
    var logFile: String? = null

    @Parameter(names = ["--users-file"], description = "File path to users CSV", required = true)
    var usersFile: String? = null

    @Parameter(names = ["--port"], description = "Port for web server", required = false)
    var port: Int? = null

    @Parameter(names = ["--secret"], description = "Secret key for JWT signing", required = true)
    var secret: String? = null
}
