package com.dev.backend.persuasion;

import com.dev.backend.ai.GeminiProperties;
import com.dev.backend.user.User;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets a cybersecurity engineer read and change the AI persuasion settings of their own organization.
 * The organization always comes from the signed-in engineer, never from the request, so one
 * organization cannot read or change another's settings. The Gemini API key, base URL and poll
 * interval are server settings: they are shown read-only and only the key's presence is reported.
 */
@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class AiConfigController {
    private final AiSettingsService aiSettings;
    private final GeminiProperties gemini;
    private final PersuasionProperties persuasion;

    public AiConfigController(AiSettingsService aiSettings, GeminiProperties gemini,
                              PersuasionProperties persuasion) {
        this.aiSettings = aiSettings;
        this.gemini = gemini;
        this.persuasion = persuasion;
    }

    public record AiConfigView(String geminiModel, String geminiBaseUrl, boolean geminiApiKeyConfigured,
                               int maxReplies, int maxGenerationAttempts, long pollIntervalMs) {}

    public record AiConfigUpdate(String geminiModel, int maxReplies, int maxGenerationAttempts) {}

    @GetMapping("/config/ai")
    public AiConfigView get(@AuthenticationPrincipal User actor) {
        return view(aiSettings.settingsFor(actor.requireOrganizationId()));
    }

    @PutMapping("/config/ai")
    public AiConfigView update(@RequestBody AiConfigUpdate request, @AuthenticationPrincipal User actor) {
        actor.requireOrganizationId();
        AiSettings changed = new AiSettings(
                request.geminiModel(), request.maxReplies(), request.maxGenerationAttempts());
        return view(aiSettings.update(actor.getOrganization(), changed));
    }

    private AiConfigView view(AiSettings settings) {
        boolean apiKeyConfigured = gemini.getApiKey() != null && !gemini.getApiKey().isBlank();
        return new AiConfigView(settings.geminiModel(), gemini.getBaseUrl(), apiKeyConfigured,
                settings.maxReplies(), settings.maxGenerationAttempts(), persuasion.getPollIntervalMs());
    }
}
