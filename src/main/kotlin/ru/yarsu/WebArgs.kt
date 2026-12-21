package ru.yarsu

import com.beust.jcommander.Parameter
import com.beust.jcommander.Parameters

@Parameters(separators = "=")
class WebArgs {
    @Parameter(names = ["--equipment-file"], description = "Legacy equipment CSV imported into an empty database")
    var filePath: String? = null

    @Parameter(names = ["--log-file"], description = "Legacy log CSV imported into an empty database")
    var logFile: String? = null

    @Parameter(names = ["--users-file"], description = "Legacy users CSV imported into an empty database")
    var usersFile: String? = null

    @Parameter(names = ["--port"], description = "Port for web server", required = false)
    var port: Int? = null

    @Parameter(names = ["--secret"], description = "Secret key for JWT signing", required = true)
    var secret: String? = null
}
