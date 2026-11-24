package com.dev.backend.gmail;

import com.dev.backend.user.User;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
public class GmailController {
    private final GmailOAuthService gmailOAuthService;

    public GmailController(GmailOAuthService gmailOAuthService) {
        this.gmailOAuthService = gmailOAuthService;
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
    @PostMapping("/gmail/connection/authorize")
    public Map<String, String> startAuthorization(@AuthenticationPrincipal User actor,
                                                  @RequestParam(defaultValue = "sender") String purpose,
                                                  HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Map.of("authorizationUrl", gmailOAuthService.startAuthorization(actor, parsePurpose(purpose)));
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
    @GetMapping("/gmail/connection/status")
    public Map<String, Boolean> connectionStatus(@AuthenticationPrincipal User actor,
                                                 HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Map<GmailConnectionPurpose, Boolean> status = gmailOAuthService.connectionStatus(actor);
        return Map.of(
                "sender", status.getOrDefault(GmailConnectionPurpose.SENDER, false),
                "reports", status.getOrDefault(GmailConnectionPurpose.REPORTS, false));
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
    @DeleteMapping("/gmail/connection")
    public void disconnect(@AuthenticationPrincipal User actor,
                           @RequestParam(defaultValue = "sender") String purpose) {
        gmailOAuthService.disconnect(actor, parsePurpose(purpose));
    }

    private static GmailConnectionPurpose parsePurpose(String value) {
        try {
            return GmailConnectionPurpose.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown Gmail connection purpose");
        }
    }

    @GetMapping(value = "/gmail/oauth/callback", produces = MediaType.TEXT_PLAIN_VALUE)
    public String callback(@RequestParam(value = "code", required = false) String code,
                           @RequestParam(value = "state", required = false) String state,
                           @RequestParam(value = "error", required = false) String error,
                           HttpServletResponse response) {
        setOAuthResponseHeaders(response);
        gmailOAuthService.completeAuthorization(code, state, error);
        return "Gmail connected. You can close this window.";
    }

    @ExceptionHandler(ResponseStatusException.class)
    public String handleAuthorizationError(ResponseStatusException error, HttpServletResponse response) {
        // Set the status directly to avoid dispatching public callback errors to protected /error.
        response.setStatus(error.getStatusCode().value());
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        setOAuthResponseHeaders(response);
        return error.getReason() == null ? "Gmail authorization failed." : error.getReason();
    }

    private void setOAuthResponseHeaders(HttpServletResponse response) {
        // Callback URLs contain an authorization code; prevent caching and referrer leaks.
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
    }
}