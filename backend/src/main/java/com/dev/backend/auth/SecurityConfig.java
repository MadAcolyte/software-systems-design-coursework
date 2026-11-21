package com.dev.backend.auth;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import java.io.IOException;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, BearerAuthFilter bearerAuthFilter)
            throws Exception {
        disableBrowserLoginMechanisms(http);
        makeStateless(http);
        requireAuthenticationExceptPublicEndpoints(http);
        writeJsonErrorResponses(http);
        http.addFilterBefore(bearerAuthFilter, AnonymousAuthenticationFilter.class);
        return http.build();
    }

    // This API accepts bearer headers, not browser cookies, so CSRF and form/basic login are not needed.
    private void disableBrowserLoginMechanisms(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable);
        http.formLogin(AbstractHttpConfigurer::disable);
        http.httpBasic(AbstractHttpConfigurer::disable);
        http.logout(AbstractHttpConfigurer::disable);
    }

    private void makeStateless(HttpSecurity http) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.requestCache(AbstractHttpConfigurer::disable);
    }

    private void requireAuthenticationExceptPublicEndpoints(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(requests -> requests
                .requestMatchers(BearerAccess::isPublic).permitAll()
                .anyRequest().authenticated());
    }

    private void writeJsonErrorResponses(HttpSecurity http) throws Exception {
        http.exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, exception) -> BearerAccess.writeUnauthorized(response))
                .accessDeniedHandler((request, response, exception) -> writeForbidden(response)));
    }

    @Bean
    public FilterRegistrationBean<BearerAuthFilter> bearerAuthFilterRegistration(BearerAuthFilter filter) {
        // Run only inside Spring Security, where the security context lifecycle is managed.
        FilterRegistrationBean<BearerAuthFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    private void writeForbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\":\"Access denied\"}");
    }
}