package com.dev.backend.auth;

import com.dev.backend.user.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.security.Principal;
import java.util.List;

@Component
public class BearerAuthFilter extends OncePerRequestFilter {
    public static final String USER_ATTRIBUTE = "com.dev.backend.auth.BearerAuthFilter.user";
    public static final String TOKEN_ATTRIBUTE = BearerAuthFilter.class.getName() + ".token";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final int MAX_AUTHORIZATION_LENGTH = 256;

    private final AuthService auth;

    public BearerAuthFilter(AuthService auth) {
        this.auth = auth;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return BearerAccess.isPublic(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain chain) throws ServletException, IOException {
        String token = extractBearerToken(request);
        if (token == null) {
            BearerAccess.writeUnauthorized(response);
            return;
        }
        User user;
        try {
            user = auth.authenticate(token);
        } catch (ResponseStatusException exception) {
            BearerAccess.writeUnauthorized(response);
            return;
        }
        response.setHeader("Cache-Control", "no-store");
        // Keep downstream failures outside the authentication catch block.
        // Authorities come from the verified database user, never from client-supplied role data.
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        List<SimpleGrantedAuthority> authorities = user.getRole() == null
                ? List.of() : List.of(new SimpleGrantedAuthority(user.getRole().name()));
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
        SecurityContextHolder.setContext(context);
        try {
            chain.doFilter(authenticatedRequest(request, user, token), response);
        } finally {
            // Servlet threads are reused; identity must not survive this request, even on failure.
            SecurityContextHolder.clearContext();
        }
    }

    private String extractBearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || header.length() <= BEARER_PREFIX.length()
                || header.length() > MAX_AUTHORIZATION_LENGTH
                || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        return header.substring(BEARER_PREFIX.length());
    }

    private HttpServletRequest authenticatedRequest(HttpServletRequest request, User user, String token) {
        // Only publish identity after the token has been verified by AuthService.
        request.setAttribute(USER_ATTRIBUTE, user);
        request.setAttribute(TOKEN_ATTRIBUTE, token);
        return new HttpServletRequestWrapper(request) {
            @Override
            public Principal getUserPrincipal() {
                return () -> user.getId().toString();
            }
        };
    }
}
