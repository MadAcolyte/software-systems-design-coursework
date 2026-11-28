package com.dev.backend.ai;

import java.util.List;
import java.util.Objects;

/**
 * Everything the model needs to continue a phishing-awareness thread, and nothing more:
 * which model the organization chose, the persona it must impersonate, the original lure,
 * the training link to steer toward, and the conversation so far ending with the target's
 * latest message. Holding plain values rather than entities keeps the AI provider independent
 * of persistence.
 */
public record PersuasionContext(
        String model,
        String personaName,
        String originalSubject,
        String originalBody,
        String trainingLink,
        List<PersuasionTurn> history) {

    public PersuasionContext {
        requireText(model, "Model");
        requireText(personaName, "Persona name");
        requireText(originalSubject, "Original subject");
        requireText(originalBody, "Original body");
        requireText(trainingLink, "Training link");
        history = List.copyOf(Objects.requireNonNull(history, "History is required"));
        if (history.isEmpty() || history.getLast().role() != ReplyRole.FROM_TARGET) {
            throw new IllegalArgumentException("History must end with the target's latest message");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }
}
