package org.protrack

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class ProTrackApplication

fun main(args: Array<String>) {
    runApplication<ProTrackApplication>(*args)
}
