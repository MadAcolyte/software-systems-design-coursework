package com.dev.backend.config;

import com.dev.backend.ai.GeminiProperties;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.persuasion.PersuasionProperties;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets a cybersecurity engineer read and adjust the AI persuasion settings from the desktop.
 * The Gemini API key stays environment-only and is never returned or set here; only its
 * presence is reported. Changes apply to the running backend and reset on restart.
 */
@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class AiConfigController {
    private static final long MIN_POLL_INTERVAL_MS = 1_000L;

    private final GeminiProperties gemini;
    private final PersuasionProperties persuasion;

    public AiConfigController(GeminiProperties gemini, PersuasionProperties persuasion) {
        this.gemini = gemini;
        this.persuasion = persuasion;
    }

    public record AiConfigView(String geminiModel, String geminiBaseUrl, boolean geminiApiKeyConfigured,
                               int maxReplies, int maxGenerationAttempts, long pollIntervalMs) {}

    public record AiConfigUpdate(String geminiModel, String geminiBaseUrl, Integer maxReplies,
                                 Integer maxGenerationAttempts, Long pollIntervalMs) {}

    @GetMapping("/config/ai")
    public AiConfigView get() {
        return new AiConfigView(gemini.getModel(), gemini.getBaseUrl(),
                gemini.getApiKey() != null && !gemini.getApiKey().isBlank(),
                persuasion.getMaxReplies(), persuasion.getMaxGenerationAttempts(), persuasion.getPollIntervalMs());
    }

    @PutMapping("/config/ai")
    public AiConfigView update(@RequestBody AiConfigUpdate request) {
        gemini.setModel(requireText(request.geminiModel(), "Gemini model"));
        gemini.setBaseUrl(requireUrl(request.geminiBaseUrl()));
        persuasion.setMaxReplies(requirePositive(request.maxReplies(), "Max replies"));
        persuasion.setMaxGenerationAttempts(requirePositive(request.maxGenerationAttempts(), "Max generation attempts"));
        persuasion.setPollIntervalMs(requirePollInterval(request.pollIntervalMs()));
        return get();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidInputException(field + " is required");
        }
        return value.trim();
    }

    private static String requireUrl(String value) {
        String url = requireText(value, "Gemini base URL");
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new InvalidInputException("Gemini base URL must start with http:// or https://");
        }
        return url;
    }

    private static int requirePositive(Integer value, String field) {
        if (value == null || value < 1) {
            throw new InvalidInputException(field + " must be at least 1");
        }
        return value;
    }

    private static long requirePollInterval(Long value) {
        if (value == null || value < MIN_POLL_INTERVAL_MS) {
            throw new InvalidInputException("Poll interval must be at least " + MIN_POLL_INTERVAL_MS + " ms");
        }
        return value;
    }
}
