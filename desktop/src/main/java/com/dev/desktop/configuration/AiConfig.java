package com.dev.desktop.configuration;

/** AI persuasion settings. The Gemini API key is never transported; only its presence is known. */
public record AiConfig(String geminiModel, String geminiBaseUrl, boolean geminiApiKeyConfigured,
                       int maxReplies, int maxGenerationAttempts, long pollIntervalMs) {
}
