package com.varun.demo

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class KotliapiApplication

fun main(args: Array<String>) {
	runApplication<KotliapiApplication>(*args)
}
