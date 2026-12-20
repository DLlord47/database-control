package ru.yarsu

import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.parse

/**
 * Класс для ручного тестирования.
 * Принимает сырой текст HTTP-запроса, выполняет его через наше приложение и печатает ответ.
 */
object HttpExecutor {
    fun executeRawRequest(
        app: HttpHandler,
        rawRequestText: String,
    ) {
        try {
            // Очищаем строку от лишних пробелов в начале/конце, сохраняя структуру HTTP
            val trimmedRequest = rawRequestText.trimIndent().trim()
            if (trimmedRequest.isBlank()) {
                println("Ошибка: Передана пустая строка запроса.")
                return
            }

            // http4k магия: парсит сырой HTTP-текст в объект Request
            val request = Request.parse(trimmedRequest)

            println("=== ИСПОЛНЯЕМ ЗАПРОС ===")
            println("${request.method} ${request.uri}")
            println("========================")

            // Передаем запрос напрямую в наше http4k приложение (без поднятия сетевого порта!)
            val response = app(request)

            // Выводим результат в красивом текстовом виде
            println("\n=== ОТВЕТ СЕРВЕРА ===")
            println("Статус: ${response.status}")
            if (response.headers.isNotEmpty()) {
                println("-- Заголовки --")
                response.headers.forEach { (name, value) -> println("$name: $value") }
            }
            println("-- Тело ответа --")
            println(response.bodyString())
            println("=====================\n")
        } catch (e: Exception) {
            println("Ошибка при парсинге или исполнении запроса: ${e.message}")
            e.printStackTrace()
        }
    }
}
