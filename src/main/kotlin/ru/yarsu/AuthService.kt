package ru.yarsu

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import java.time.Instant
import java.util.Date
import java.util.UUID

private const val TOKEN_EXPIRATION_SECONDS = 86400L // 24 часа

object AuthService {
    private lateinit var algorithm: Algorithm

    fun initialize(secret: String) {
        algorithm = Algorithm.HMAC512(secret)
    }

    fun getUserIdFromToken(token: String): UUID? {
        return try {
            val verifier = JWT.require(algorithm).build()
            val decoded = verifier.verify(token)

            val expiresAt = decoded.expiresAt
            if (expiresAt == null) {
                // println("Token missing 'exp' claim")
                return null
            }

            val subject = decoded.subject
            if (subject == null) {
                // println("Token missing 'sub' claim")
                return null
            }

            if (expiresAt.before(Date())) {
                // println("Token expired")
                return null
            }

            try {
                UUID.fromString(decoded.subject)
            } catch (e: IllegalArgumentException) {
                // println("Invalid subject format: ${decoded.subject}")
                return null
            }
        } catch (e: JWTVerificationException) {
            // println("Token validation failed: ${e.message}")
            null
        }
    }

    fun generateToken(
        userId: UUID,
        email: String,
        role: String,
    ): String =
        JWT
            .create()
            .withSubject(userId.toString()) // sub — ID пользователя
            .withClaim("email", email) // email — для информации
            .withClaim("role", role) // role — для проверки прав
            .withIssuedAt(Date.from(Instant.now())) // время выдачи
            .withExpiresAt(Date.from(Instant.now().plusSeconds(TOKEN_EXPIRATION_SECONDS)))
            .sign(algorithm)
}
