package com.dev.backend.config;

import com.dev.backend.ai.GeminiProperties;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.persuasion.PersuasionProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiConfigControllerTest {
    private final GeminiProperties gemini = new GeminiProperties();
    private final PersuasionProperties persuasion = new PersuasionProperties();
    private final AiConfigController controller = new AiConfigController(gemini, persuasion);

    @Test
    void reportsApiKeyPresenceWithoutReturningTheKey() {
        gemini.setApiKey("secret-value");
        AiConfigController.AiConfigView view = controller.get();
        assertTrue(view.geminiApiKeyConfigured());
        assertEquals(gemini.getModel(), view.geminiModel());

        gemini.setApiKey("");
        assertFalse(controller.get().geminiApiKeyConfigured());
    }

    @Test
    void updateAppliesValidValuesToTheLiveBeans() {
        AiConfigController.AiConfigView view = controller.update(
                new AiConfigController.AiConfigUpdate("gemini-x", "https://example.com/v1", 5, 4, 15000L));

        assertEquals("gemini-x", gemini.getModel());
        assertEquals("https://example.com/v1", gemini.getBaseUrl());
        assertEquals(5, persuasion.getMaxReplies());
        assertEquals(4, persuasion.getMaxGenerationAttempts());
        assertEquals(15000L, persuasion.getPollIntervalMs());
        assertEquals("gemini-x", view.geminiModel());
    }

    @Test
    void updateRejectsInvalidValues() {
        assertThrows(InvalidInputException.class, () -> controller.update(
                new AiConfigController.AiConfigUpdate(" ", "https://x", 1, 1, 1000L)));
        assertThrows(InvalidInputException.class, () -> controller.update(
                new AiConfigController.AiConfigUpdate("m", "ftp://x", 1, 1, 1000L)));
        assertThrows(InvalidInputException.class, () -> controller.update(
                new AiConfigController.AiConfigUpdate("m", "https://x", 0, 1, 1000L)));
        assertThrows(InvalidInputException.class, () -> controller.update(
                new AiConfigController.AiConfigUpdate("m", "https://x", 1, 1, 500L)));
    }
}
