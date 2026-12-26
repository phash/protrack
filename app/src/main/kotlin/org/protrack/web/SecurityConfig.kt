package org.protrack.web

import jakarta.servlet.DispatcherType
import org.protrack.identity.Accounts
import org.protrack.project.AccessTokens
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.session.autoconfigure.DefaultCookieSerializerCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.AccountStatusUserDetailsChecker
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.ProviderManager
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.AuthorizationFilter
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy
import org.springframework.security.web.csrf.CsrfFilter
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.security.web.servletapi.SecurityContextHolderAwareRequestFilter
import org.springframework.security.web.util.matcher.OrRequestMatcher
import org.springframework.session.Session
import org.springframework.session.SessionRepository

/**
 * Zwei Filterketten: Anfragen mit `Authorization` nur mit einem Token im Auftrag ([tokenFilterChain]), alle anderen mit einer Sitzung.
 *
 * Sitzung in PostgreSQL (Spring Session JDBC), kein Formular-Login, kein Basic. Unangemeldet gibt es 401 ohne
 * Weiterleitung, verboten 403, beides als `problem+json`. CSRF per Cookie `XSRF-TOKEN` und Kopfzeile `X-XSRF-TOKEN`.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {
    /**
     * Sitzungscookie unabhängig von der Auslieferung (eingebetteter Server oder Testkontext) immer `HttpOnly`,
     * `SameSite=Lax` und `Secure` nach `protrack.cookie-secure`.
     */
    @Bean
    fun sessionCookieCustomizer(
        @Value("\${protrack.cookie-secure}") secure: Boolean,
    ) = DefaultCookieSerializerCustomizer {
        it.setUseHttpOnlyCookie(true)
        it.setSameSite("Lax")
        it.setUseSecureCookie(secure)
    }

    @Bean
    fun csrfTokenRepository(): CsrfTokenRepository = CookieCsrfTokenRepository.withHttpOnlyFalse()

    @Bean
    fun securityContextRepository(): SecurityContextRepository = HttpSessionSecurityContextRepository()

    /** Für die Anmeldung im Controller: neue Sitzungs-ID und neues CSRF-Token. */
    @Bean
    fun sessionAuthenticationStrategy(csrfTokenRepository: CsrfTokenRepository): SessionAuthenticationStrategy =
        CompositeSessionAuthenticationStrategy(
            listOf(ChangeSessionIdAuthenticationStrategy(), CsrfAuthenticationStrategy(csrfTokenRepository)),
        )

    /** Statusprüfung erst nach dem Passwortvergleich: gleiche Laufzeit für gesperrte, eingeladene und aktive Konten. */
    @Bean
    fun authenticationManager(
        accounts: Accounts,
        passwordEncoder: PasswordEncoder,
    ): AuthenticationManager {
        val encoder = BcryptLimitPasswordEncoder(passwordEncoder)
        val provider = DaoAuthenticationProvider(AccountUserDetailsService(accounts, encoder))
        provider.setPasswordEncoder(encoder)
        provider.setPreAuthenticationChecks { }
        provider.setPostAuthenticationChecks(AccountStatusUserDetailsChecker())
        return ProviderManager(provider)
    }

    /**
     * Zustandslos (Spec S1-7 4.3): keine Sitzung, kein CSRF, keine Abmeldung, keine offenen Pfade. [TokenAuthenticationFilter] lässt nur
     * angemeldete Anfragen durch, in jedem `DispatcherType`; was sie erreichen, entscheidet danach [TokenGate].
     */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    fun tokenFilterChain(
        http: HttpSecurity,
        tokens: AccessTokens,
    ): SecurityFilterChain {
        val contexts = RequestAttributeSecurityContextRepository()
        http
            .securityMatcher(::isTokenRequest)
            .csrf { it.disable() }
            .logout { it.disable() }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .requestCache { it.disable() }
            .anonymous { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .securityContext { it.securityContextRepository(contexts) }
            .exceptionHandling {
                it.authenticationEntryPoint { _, response, _ -> refuseToken(response) }
                it.accessDeniedHandler { _, response, _ -> forbidToken(response) }
            }.authorizeHttpRequests {
                it.requestMatchers(PathPatternRequestMatcher.withDefaults().matcher("/api/v1/admin/**")).denyAll()
                it.anyRequest().authenticated()
            }.addFilterBefore(TokenAuthenticationFilter(tokens, contexts), SecurityContextHolderAwareRequestFilter::class.java)
        return http.build()
    }

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        accounts: Accounts,
        csrfTokenRepository: CsrfTokenRepository,
        securityContextRepository: SecurityContextRepository,
        sessions: SessionRepository<out Session>,
    ): SecurityFilterChain {
        val path = PathPatternRequestMatcher.withDefaults()
        // Hier geht es auch weiter, wenn die mitgeschickte Sitzung zu Ende ist.
        val withoutLogin =
            OrRequestMatcher(
                path.matcher(HttpMethod.POST, "/api/v1/session"),
                path.matcher(HttpMethod.GET, "/api/v1/password-links/**"),
                path.matcher(HttpMethod.POST, "/api/v1/password-links/**"),
            )
        val adminOnly =
            AuthorizationManager<RequestAuthorizationContext> { _, context ->
                AuthorizationDecision(ActiveAccountFilter.account(context.request)?.isAdmin == true)
            }
        http
            .csrf {
                it.spa()
                it.csrfTokenRepository(csrfTokenRepository)
            }.formLogin { it.disable() }
            .httpBasic { it.disable() }
            .requestCache { it.disable() }
            .securityContext { it.securityContextRepository(securityContextRepository) }
            .logout {
                it.logoutRequestMatcher(path.matcher(HttpMethod.DELETE, "/api/v1/session"))
                it.logoutSuccessHandler(HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT))
            }.exceptionHandling {
                it.authenticationEntryPoint { _, response, _ ->
                    Problems.write(response, HttpStatus.UNAUTHORIZED, Problems.AUTH_REQUIRED)
                }
                it.accessDeniedHandler { _, response, _ ->
                    Problems.write(response, HttpStatus.FORBIDDEN, Problems.AUTH_FORBIDDEN)
                }
            }.authorizeHttpRequests {
                it.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                it.requestMatchers(withoutLogin, path.matcher(HttpMethod.GET, "/api/v1/session")).permitAll()
                it.requestMatchers(path.matcher("/api/v1/admin/**")).access(adminOnly)
                it.anyRequest().authenticated()
            }.addFilterAfter(CsrfCookieFilter(), CsrfFilter::class.java)
            .addFilterBefore(ActiveAccountFilter(accounts, sessions, withoutLogin), AuthorizationFilter::class.java)
        return http.build()
    }
}
