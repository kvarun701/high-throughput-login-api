package com.varun.demo.service

import com.varun.demo.dto.AuthResponse
import com.varun.demo.dto.LoginRequest
import com.varun.demo.dto.RegisterRequest
import com.varun.demo.model.User
import com.varun.demo.repository.UserRepository
import com.varun.demo.security.JwtUtils
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

import org.springframework.cache.annotation.CacheEvict

@Service
class AuthService(
    private val userRepository: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtUtils: JwtUtils
) {

    @Transactional(readOnly = true)
    fun login(request: LoginRequest): AuthResponse {
        val user = userRepository.findByEmail(request.email)
            ?: throw BadCredentialsException("Invalid email or password")

        if (!passwordEncoder.matches(request.password, user.passwordHash)) {
            throw BadCredentialsException("Invalid email or password")
        }

        val token = jwtUtils.generateToken(user.email)
        return AuthResponse(
            token = token,
            email = user.email,
            name = user.name
        )
    }

    @Transactional
    @CacheEvict(value = ["users"], key = "#request.email")
    fun register(request: RegisterRequest): AuthResponse {
        if (userRepository.findByEmail(request.email) != null) {
            throw IllegalArgumentException("Email is already registered")
        }

        val encodedPassword = passwordEncoder.encode(request.password)!!
        val user = User(
            email = request.email,
            passwordHash = encodedPassword,
            name = request.name
        )
        val savedUser = userRepository.save(user)

        val token = jwtUtils.generateToken(savedUser.email)
        return AuthResponse(
            token = token,
            email = savedUser.email,
            name = savedUser.name
        )
    }
}
