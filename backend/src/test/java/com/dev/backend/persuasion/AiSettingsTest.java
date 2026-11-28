package com.dev.backend.persuasion;

import com.dev.backend.error.InvalidInputException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiSettingsTest {

    @Test
    void acceptsLimitsAtBothBoundsAndTrimsTheModel() {
        AiSettings lowest = new AiSettings("  gemini-2.5-flash  ", 1, 1);
        AiSettings highest = new AiSettings("gemini-2.5-flash", AiSettings.MAX_LIMIT, AiSettings.MAX_LIMIT);

        assertEquals("gemini-2.5-flash", lowest.geminiModel());
        assertEquals(1, lowest.maxReplies());
        assertEquals(AiSettings.MAX_LIMIT, highest.maxGenerationAttempts());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "../tunedModels/x", "gemini/other", "gemini?key=x", "gemini 2"})
    void rejectsModelsThatAreNotPlainIdentifiers(String model) {
        assertThrows(InvalidInputException.class, () -> new AiSettings(model, 3, 3));
    }

    @Test
    void rejectsMissingModel() {
        assertThrows(InvalidInputException.class, () -> new AiSettings(null, 3, 3));
    }

    @Test
    void rejectsLimitsOutsideTheAllowedRange() {
        assertThrows(InvalidInputException.class, () -> new AiSettings("gemini", 0, 3));
        assertThrows(InvalidInputException.class, () -> new AiSettings("gemini", 3, 0));
        assertThrows(InvalidInputException.class, () -> new AiSettings("gemini", AiSettings.MAX_LIMIT + 1, 3));
        assertThrows(InvalidInputException.class, () -> new AiSettings("gemini", 3, AiSettings.MAX_LIMIT + 1));
    }
}
