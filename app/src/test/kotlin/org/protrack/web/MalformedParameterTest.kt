package org.protrack.web

import org.apache.catalina.startup.Tomcat
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import java.net.Socket
import java.nio.file.Path

/** Ungültige Prozentkodierung in der Adresse. Erst Tomcat weist sie ab, darum läuft hier ein echter Server statt MockMvc. */
@ExtendWith(OutputCaptureExtension::class)
class MalformedParameterTest {
    @EnableWebMvc
    class Mvc

    @RestController
    class Echo {
        @GetMapping("/echo")
        fun echo(
            @RequestParam(required = false) text: String?,
        ) = "found:$text"
    }

    @Test
    fun `a malformed parameter is answered like any unreadable request and leaves no text in the log`(
        output: CapturedOutput,
        @TempDir directory: Path,
    ) {
        val tomcat = Tomcat()
        tomcat.setBaseDir("$directory")
        tomcat.setPort(0)
        val beans = AnnotationConfigWebApplicationContext()
        beans.register(Mvc::class.java, Echo::class.java, ProblemHandler::class.java)
        val context = tomcat.addContext("", "$directory")
        Tomcat.addServlet(context, "mvc", DispatcherServlet(beans))
        context.addServletMappingDecoded("/", "mvc")
        val port = tomcat.connector.also { tomcat.start() }.localPort
        try {
            fun get(query: String) =
                Socket("127.0.0.1", port).use { socket ->
                    socket.getOutputStream().write("GET /echo?$query HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n".toByteArray())
                    socket.getInputStream().readAllBytes().decodeToString()
                }
            assertThat(get("text=ok")).startsWith("HTTP/1.1 200").contains("found:ok")
            for (bad in listOf("%zz", "%", "%FF", "a%C3")) {
                assertThat(get("text=geheimwort$bad"))
                    .describedAs(bad)
                    .startsWith("HTTP/1.1 400")
                    .containsIgnoringCase("Content-Type: application/problem+json")
                    .contains("\"key\":\"request.invalid\"")
                    .doesNotContain("geheimwort")
            }
            assertThat(output.all).doesNotContain("geheimwort")
        } finally {
            tomcat.stop()
            tomcat.destroy()
        }
    }
}
