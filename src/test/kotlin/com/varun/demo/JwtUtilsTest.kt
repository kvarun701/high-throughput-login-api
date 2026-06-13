package com.varun.demo

import com.varun.demo.security.JwtUtils
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class JwtUtilsTest {

    private val jwtSecret = "4qrc8e7t9yudijfkgihruewyt78i9o0p1q2w3e4r5t6y7u8i9o0p1q2w3e4r5t6y"
    private val jwtExpirationMs = 3600000L // 1 hour
    private val jwtUtils = JwtUtils(jwtSecret, jwtExpirationMs)

    @Test
    fun `should generate valid token and extract email`() {
        val email = "student@example.com"
        val token = jwtUtils.generateToken(email)

        assertNotNull(token)
        assertTrue(jwtUtils.validateToken(token))
        assertEquals(email, jwtUtils.getEmailFromToken(token))
    }

    @Test
    fun `should fail validation for expired or malformed token`() {
        val invalidToken = "invalid.token.signature"
        assertFalse(jwtUtils.validateToken(invalidToken))
    }
}
