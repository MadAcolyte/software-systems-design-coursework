package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.SessionLogin;
import phishing_simulation.com.phishing_simulation_system.api.SessionView;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.service.auth.SessionIdentity;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/session")
public class SessionController {
    private final SessionAuthentication authentication;

    public SessionController(SessionAuthentication authentication) {
        this.authentication = authentication;
    }


    @PostMapping("/login")
    SessionView login(@RequestBody SessionLogin input, HttpServletRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        String code = null;
        try {
            code = Organization.normalizeCode(input.organizationCode());
        } catch (RuntimeException ignored) {
            fields.put("organizationCode", "Use 1-32 letters, digits or hyphens");
        }
        if (input.email() == null || input.email().length() > 254 || !input.email().strip().matches("[^\\s@]+@[^\\s@]+"))
            fields.put("email", "A valid email is required");
        if (input.password() == null || input.password().isEmpty() || input.password().length() > 1024)
            fields.put("password", "Use 1-1024 characters");
        if (!fields.isEmpty()) throw new ApiFailure(400, "INVALID_FIELDS", "Check the supplied fields", fields);
        SessionIdentity identity = authentication.login(code, input.email().strip().toLowerCase(Locale.ROOT), input.password().toCharArray());
        HttpSession previous = request.getSession(false);
        if (previous != null) previous.invalidate();
        HttpSession session = request.getSession(true);
        String csrf = UUID.randomUUID().toString();
        session.setAttribute(SessionFilter.IDENTITY, identity);
        session.setAttribute(SessionFilter.CSRF, csrf);
        return new SessionView(identity, csrf);
    }

    @GetMapping
    SessionView current(HttpServletRequest request) {
        return new SessionView((SessionIdentity) request.getAttribute(SessionFilter.IDENTITY),
                (String) request.getSession(false).getAttribute(SessionFilter.CSRF));
    }

    @PostMapping("/logout")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        request.getSession(false).invalidate();
    }
}
