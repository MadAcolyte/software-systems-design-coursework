package phishing_simulation.com.phishing_simulation_system.backend.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.UUID;
import phishing_simulation.com.phishing_simulation_system.service.auth.SessionIdentity;


@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SessionFilter extends OncePerRequestFilter {
    public static final String IDENTITY = SessionIdentity.class.getName();
    public static final String ACTOR = "actorContext";
    public static final String CSRF = "csrfToken";
    private final SessionAuthentication authentication;
    private final ObjectMapper mapper;
    public SessionFilter(SessionAuthentication authentication, ObjectMapper mapper) {
        this.authentication = authentication; this.mapper = mapper;
    }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlation = UUID.randomUUID().toString();
        request.setAttribute("correlationId", correlation);
        response.setHeader("X-Correlation-ID", correlation);
        response.setHeader("Cache-Control", "no-store");
        // Match Spring MVC's removal of path parameters so matrix parameters cannot bypass protection.
        String path = request.getServletPath().replaceAll(";[^/]*", "");
        boolean login = path.equals("/api/session/login") && request.getMethod().equals("POST");
        boolean privateRoute = path.equals("/api") || path.startsWith("/api/");
        try {
            // Browser login CSRF is prevented even before a session exists.
            if ((privateRoute && !Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod()))
                    && request.getHeader("Origin") != null)
                throw new ApiFailure(403, "ORIGIN_FORBIDDEN", "Browser mutations are not supported");
            if (privateRoute && !login) {
                HttpSession session = request.getSession(false);
                if (session == null || !(session.getAttribute(IDENTITY) instanceof SessionIdentity stored))
                    throw new ApiFailure(401, "SESSION_EXPIRED", "Session expired; sign in again");
                SessionIdentity current;
                try { current = authentication.current(stored); }
                catch (ApiFailure failure) { session.invalidate(); throw failure; }
                request.setAttribute(IDENTITY, current);
                request.setAttribute(ACTOR, current.actor());
                if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())) {
                    String expected = (String) session.getAttribute(CSRF);
                    String supplied = request.getHeader("X-CSRF-Token");
                    if (expected == null || supplied == null || !MessageDigest.isEqual(
                            expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8)))
                        throw new ApiFailure(403, "CSRF_INVALID", "Obtain and send the session CSRF token");
                }
            }
        } catch (RuntimeException error) {
            ApiFailure failure = ApiErrors.classify(error);
            response.setStatus(failure.status);
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), ApiErrors.body(failure, request));
            return;
        }
        chain.doFilter(request, response);
    }
}
