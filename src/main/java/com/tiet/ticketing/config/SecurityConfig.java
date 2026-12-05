package com.tiet.ticketing.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tiet.ticketing.dto.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

import java.security.SecureRandom;
import java.util.Base64;

import static org.springframework.security.web.util.matcher.AntPathRequestMatcher.antMatcher;

/**
 * Web security.
 * <ul>
 *   <li>The public box office (events, seat maps, checkout, tickets) needs no account.</li>
 *   <li>The back office exposes customer names and the live lock table, so it requires a
 *       signed-in administrator.</li>
 *   <li>Every state-changing request carries a CSRF token. Without it, any website a customer
 *       visited could post to {@code /api/.../holds} using the customer's session cookie and
 *       silently grab or release their seats.</li>
 *   <li>A strict Content-Security-Policy allows scripts only from this origin, so even an
 *       injected {@code <script>} tag would not run.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' https://fonts.googleapis.com",
            "font-src 'self' https://fonts.gstatic.com",
            "img-src 'self' data:",
            "connect-src 'self'",
            "object-src 'none'",
            "frame-ancestors 'none'",
            "base-uri 'self'",
            "form-action 'self'");

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper objectMapper) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(antMatcher("/admin"), antMatcher("/admin/**")).hasRole("ADMIN")
                        .anyRequest().permitAll())
                .formLogin(form -> form
                        .loginPage("/login")
                        .defaultSuccessUrl("/admin", true)
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/?signedout"))
                .exceptionHandling(ex -> ex
                        .defaultAccessDeniedHandlerFor(jsonAccessDenied(objectMapper), antMatcher("/api/**")))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                        .referrerPolicy(ref -> ref.policy(
                                ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=()")));
        return http.build();
    }

    /** API callers get the same JSON error body as every other failure, not an HTML page. */
    private static AccessDeniedHandler jsonAccessDenied(ObjectMapper objectMapper) {
        return (request, response, denied) -> {
            response.setStatus(HttpStatus.FORBIDDEN.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(), ApiError.of("CSRF_REJECTED",
                    "This request was missing a valid security token. Reload the page and try again."));
        };
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder(); // bcrypt by default
    }

    @Bean
    UserDetailsService backOfficeUsers(TicketingProperties props, PasswordEncoder encoder) {
        String password = props.getAdmin().getPassword();
        if (password == null || password.isBlank()) {
            byte[] random = new byte[15];
            new SecureRandom().nextBytes(random);
            password = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            log.warn("No ticketing.admin.password configured. Generated back-office password for '{}': {}",
                    props.getAdmin().getUsername(), password);
        }
        return new InMemoryUserDetailsManager(User.withUsername(props.getAdmin().getUsername())
                .password(encoder.encode(password))
                .roles("ADMIN")
                .build());
    }
}
