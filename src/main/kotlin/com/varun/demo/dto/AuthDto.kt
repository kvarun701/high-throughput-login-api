package com.varun.demo.dto

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class LoginRequest(
    @field:NotBlank(message = "Email must not be blank")
    @field:Email(message = "Invalid email format")
    val email: String,

    @field:NotBlank(message = "Password must not be blank")
    @field:Size(min = 6, max = 40, message = "Password must be between 6 and 40 characters")
    val password: String
)

data class RegisterRequest(
    @field:NotBlank(message = "Email must not be blank")
    @field:Email(message = "Invalid email format")
    val email: String,

    @field:NotBlank(message = "Password must not be blank")
    @field:Size(min = 6, max = 40, message = "Password must be between 6 and 40 characters")
    val password: String,

    @field:NotBlank(message = "Name must not be blank")
    @field:Size(max = 50)
    val name: String
)

data class AuthResponse(
    val token: String,
    val tokenType: String = "Bearer",
    val email: String,
    val name: String
)
