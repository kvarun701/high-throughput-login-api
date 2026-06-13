package com.varun.demo.repository

import com.varun.demo.model.User
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

import org.springframework.cache.annotation.Cacheable

@Repository
interface UserRepository : JpaRepository<User, Long> {
    @Cacheable(value = ["users"], key = "#email", unless = "#result == null")
    fun findByEmail(email: String): User?
}
