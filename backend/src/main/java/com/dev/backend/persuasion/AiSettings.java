package com.dev.backend.persuasion;

import com.dev.backend.error.InvalidInputException;

import java.util.regex.Pattern;

/**
 * The AI persuasion settings one organization uses: which Gemini model writes and reviews its
 * replies, and how far the loop may go. The only place these values are validated.
 */
public record AiSettings(String geminiModel, int maxReplies, int maxGenerationAttempts) {
    static final int MAX_LIMIT = 50;

    // The model name becomes part of the Gemini URL path, so only plain model identifiers are allowed.
    private static final Pattern MODEL_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,99}");

    public AiSettings {
        if (geminiModel == null || geminiModel.isBlank()) {
            throw new InvalidInputException("Gemini model is required");
        }
        geminiModel = geminiModel.strip();
        if (!MODEL_NAME.matcher(geminiModel).matches()) {
            throw new InvalidInputException("Gemini model may contain only letters, digits, '.', '_' and '-'");
        }
        requireWithinLimit(maxReplies, "Max replies");
        requireWithinLimit(maxGenerationAttempts, "Max generation attempts");
    }

    private static void requireWithinLimit(int value, String field) {
        if (value < 1 || value > MAX_LIMIT) {
            throw new InvalidInputException(field + " must be between 1 and " + MAX_LIMIT);
        }
    }
}
