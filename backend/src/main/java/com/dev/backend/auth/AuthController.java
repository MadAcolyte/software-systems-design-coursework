package com.dev.backend.auth;

import com.dev.backend.user.User;
import com.dev.backend.user.UserResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/auth/login")
    public AuthService.Token login(@RequestBody LoginRequest credentials, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return auth.login(credentials.email(), credentials.password());
    }

    @GetMapping("/auth/me")
    public UserResponse me(@AuthenticationPrincipal User user) {
        return UserResponse.from(user);
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        auth.logout((String) request.getAttribute(BearerAuthFilter.TOKEN_ATTRIBUTE));
    }

    public record LoginRequest(String email, char[] password) {}
}
