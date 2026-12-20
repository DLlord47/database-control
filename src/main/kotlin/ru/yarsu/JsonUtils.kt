package ru.yarsu

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import org.http4k.core.Request
import org.http4k.core.Response

val objectMapper = ObjectMapper().registerKotlinModule()

inline fun <reified T> Request.parseBody(): T = objectMapper.readValue(this.bodyString())

fun <T> Response.withJson(body: T): Response =
    this
        .header("Content-Type", "application/json; charset=utf-8")
        .body(objectMapper.writeValueAsString(body))
