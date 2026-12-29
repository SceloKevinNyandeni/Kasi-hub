package co.za.kasihub.Config;

import co.za.kasihub.admin.AdminAuthService;
import co.za.kasihub.admin.AdminSessionAuthenticationFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final List<String> allowedOrigins;
    private final boolean csrfCookieSecure;
    private final String csrfCookieSameSite;
    private final String csrfCookiePath;
    private final String csrfCookieDomain;
    private final int serverPort;
    private final int managementPort;

    public SecurityConfig(
            @Value("${kasihub.cors.allowed-origins:http://localhost:5173,http://127.0.0.1:5173}") String allowedOriginsCsv,
            @Value("${kasihub.csrf.cookie-secure:${kasihub.user.session.cookie-secure:false}}") boolean csrfCookieSecure,
            @Value("${kasihub.csrf.cookie-same-site:${kasihub.user.session.cookie-same-site:Lax}}") String csrfCookieSameSite,
            @Value("${kasihub.csrf.cookie-path:/}") String csrfCookiePath,
            @Value("${kasihub.csrf.cookie-domain:}") String csrfCookieDomain,
            @Value("${server.port:8080}") int serverPort,
            @Value("${management.server.port:${server.port:8080}}") int managementPort
    ) {
        this.allowedOrigins = Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        this.csrfCookieSecure = csrfCookieSecure;
        this.csrfCookieSameSite = StringUtils.hasText(csrfCookieSameSite) ? csrfCookieSameSite.trim() : "Lax";
        this.csrfCookiePath = StringUtils.hasText(csrfCookiePath) ? csrfCookiePath.trim() : "/";
        this.csrfCookieDomain = StringUtils.hasText(csrfCookieDomain) ? csrfCookieDomain.trim() : null;
        this.serverPort = serverPort;
        this.managementPort = managementPort;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "Accept", "X-XSRF-TOKEN", "Authorization"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private CookieCsrfTokenRepository createCsrfTokenRepository() {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookiePath(csrfCookiePath);
        repository.setCookieCustomizer(builder -> {
            builder.sameSite(csrfCookieSameSite)
                    .secure(csrfCookieSecure);
            if (csrfCookieDomain != null) {
                builder.domain(csrfCookieDomain);
            }
        });
        return repository;
    }

    private void applySecurityHeaders(HttpSecurity http) throws Exception {
        http.headers(headers -> headers
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(referrer ->
                        referrer.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                .httpStrictTransportSecurity(hsts -> hsts
                        .includeSubDomains(true)
                        .maxAgeInSeconds(31536000))
                .contentSecurityPolicy(csp -> csp
                        .policyDirectives("default-src 'none'; frame-ancestors 'none'"))
        );
    }

    /**
     * Internal-only management port SecurityFilterChain.
     * Only activates when management.server.port differs from server.port (staging/prod),
     * exposing /actuator/health/** and /actuator/prometheus exclusively on the private management port.
     */
    @Bean
    @Order(0)
    public SecurityFilterChain managementSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .securityMatcher(request ->
                        managementPort != serverPort && request.getLocalPort() == managementPort)
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET,
                                "/actuator/health",
                                "/actuator/health/liveness",
                                "/actuator/health/readiness",
                                "/actuator/prometheus",
                                "/actuator/info"
                        ).permitAll()
                        .anyRequest().denyAll()
                );

        return http.build();
    }

    /**
     * Dedicated, isolated SecurityFilterChain for the Kasi Hub Admin Portal (/api/admin/**).
     * Operates statelessly on the dedicated KASIHUB_ADMIN_SESSION HttpOnly cookie,
     * enforces SPA Cookie CSRF protection, and never accepts regular-user JSESSIONID sessions.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain adminSecurityFilterChain(
            HttpSecurity http,
            ObjectProvider<AdminAuthService> adminAuthServiceProvider
    ) throws Exception {
        applySecurityHeaders(http);

        http
                .securityMatcher("/api/admin/**")
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(createCsrfTokenRepository())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                )
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write(
                                    "{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"Administrator authentication is required.\"}"
                            );
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            response.getWriter().write(
                                    "{\"status\":403,\"error\":\"Forbidden\",\"message\":\"Insufficient administrator permissions or invalid CSRF token.\"}"
                            );
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/api/admin/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/admin/auth/login", "/api/admin/auth/logout").permitAll()
                        .requestMatchers("/api/admin/accounts/**").hasRole("SUPER_ADMIN")
                        .anyRequest().hasRole("ADMIN")
                );

        AdminAuthService adminAuthService = adminAuthServiceProvider.getIfAvailable();
        if (adminAuthService != null) {
            http.addFilterBefore(
                    new AdminSessionAuthenticationFilter(adminAuthService),
                    UsernamePasswordAuthenticationFilter.class
            );
        }

        return http.build();
    }

    /**
     * Regular user-facing SecurityFilterChain with SPA Cookie CSRF protection,
     * hardened security headers, and strict isolation from direct user-table endpoints.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository securityContextRepository)
            throws Exception {
        applySecurityHeaders(http);

        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(createCsrfTokenRepository())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                )
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                .securityContext(ctx -> ctx.securityContextRepository(securityContextRepository))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/actuator/health",
                                "/actuator/health/liveness",
                                "/actuator/health/readiness"
                        ).permitAll()
                        .requestMatchers("/actuator/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/csrf", "/api/public/capabilities").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/forgot-password",
                                "/api/auth/verify-reset-code",
                                "/api/auth/reset-password"
                        ).permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/users/register",
                                "/api/users/login",
                                "/api/users/logout"
                        ).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/users/me").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/users/me/profile").authenticated()
                        .requestMatchers(HttpMethod.DELETE, "/api/users/me").authenticated()
                        // Deny direct user-table enumeration and management endpoints on the user chain
                        .requestMatchers(HttpMethod.GET,
                                "/api/users",
                                "/api/users/email",
                                "/api/users/full-name",
                                "/api/users/exists",
                                "/api/users/role/**",
                                "/api/users/date-range",
                                "/api/users/{id}"
                        ).denyAll()
                        .requestMatchers(HttpMethod.POST, "/api/users").denyAll()
                        .requestMatchers(HttpMethod.PUT, "/api/users/{id}").denyAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/users/{id}").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/listings/my").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/v1/listings/nearby", "/api/v1/listings/{id}").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/categories", "/api/v1/categories/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/locations/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/listings").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/listings/{id}", "/api/v1/listings/{id}/status").authenticated()
                        .requestMatchers("/api/v1/messages/**").authenticated()
                        .requestMatchers("/ws", "/ws/**").authenticated()
                        .anyRequest().authenticated()
                );

        return http.build();
    }

    /**
     * Spring Security recommended SPA CSRF handler: accepts raw X-XSRF-TOKEN header values
     * read from the XSRF-TOKEN cookie while preserving BREACH-safe XOR handling for form params.
     */
    static final class SpaCsrfTokenRequestHandler implements CsrfTokenRequestHandler {
        private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
        private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
            this.xor.handle(request, response, csrfToken);
            csrfToken.get();
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
            String headerValue = request.getHeader(csrfToken.getHeaderName());
            return (StringUtils.hasText(headerValue) ? this.plain : this.xor).resolveCsrfTokenValue(request, csrfToken);
        }
    }

    /**
     * Eagerly resolves deferred CSRF tokens so the XSRF-TOKEN cookie is set on GET responses.
     */
    static final class CsrfCookieFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(
                HttpServletRequest request,
                HttpServletResponse response,
                FilterChain filterChain
        ) throws ServletException, IOException {
            CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
            if (csrfToken != null) {
                csrfToken.getToken();
            }
            filterChain.doFilter(request, response);
        }
    }
}
