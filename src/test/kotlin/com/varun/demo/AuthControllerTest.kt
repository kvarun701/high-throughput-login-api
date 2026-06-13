package com.varun.demo

import com.fasterxml.jackson.databind.ObjectMapper
import com.varun.demo.controller.AuthController
import com.varun.demo.dto.AuthResponse
import com.varun.demo.dto.LoginRequest
import com.varun.demo.exception.GlobalExceptionHandler
import com.varun.demo.service.AuthService
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.Mockito
import org.mockito.MockitoAnnotations
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

class AuthControllerTest {

    private lateinit var mockMvc: MockMvc

    @Mock
    private lateinit var authService: AuthService

    @InjectMocks
    private lateinit var authController: AuthController

    private val objectMapper = ObjectMapper()

    @BeforeEach
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
    }

    @Test
    fun `should login successfully with valid credentials`() {
        val request = LoginRequest("student@example.com", "password123")
        val response = AuthResponse("mock-jwt-token", "Bearer", "student@example.com", "Student Name")

        Mockito.`when`(authService.login(request)).thenReturn(response)

        mockMvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.token").value("mock-jwt-token"))
            .andExpect(jsonPath("$.email").value("student@example.com"))
            .andExpect(jsonPath("$.name").value("Student Name"))
    }

    @Test
    fun `should return bad request when email is invalid`() {
        val request = LoginRequest("invalid-email", "password123")

        mockMvc.perform(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.message").value("Validation failed"))
            .andExpect(jsonPath("$.errors.email").exists())
    }
}
