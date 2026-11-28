package com.dev.backend.ai;

import org.springframework.stereotype.Service;

/** Asks Google Gemini for the next persuasive reply; the HTTP details live in {@link GeminiClient}. */
@Service
public class GeminiReplyGenerator implements AiReplyGenerator {
    private final GeminiClient gemini;

    GeminiReplyGenerator(GeminiClient gemini) {
        this.gemini = gemini;
    }

    @Override
    public String composeReply(PersuasionContext context) {
        return gemini.generateText(
                context.model(),
                PersuasionPrompt.systemInstruction(context),
                PersuasionPrompt.conversation(context));
    }
}
