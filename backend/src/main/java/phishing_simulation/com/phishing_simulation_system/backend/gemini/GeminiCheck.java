package phishing_simulation.com.phishing_simulation_system.backend.gemini;

import phishing_simulation.com.phishing_simulation_system.ai.AiRequest;
import phishing_simulation.com.phishing_simulation_system.ai.ValidatedAiClient;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;

import java.time.Clock;
import java.util.List;

/**
 * Explicit generation/review check using fictional data. Does not access Gmail or the database.
 */
public final class GeminiCheck {
    private GeminiCheck() {
    }

    public static void main(String[] args) {
        var provider = new GeminiProvider(System.getenv("GEMINI_API_KEY"), System.getenv("GEMINI_MODEL"));
        var scope = new Scope(1, 1, 1);
        var request = new AiRequest(scope, "provider-check", "A fictional internal training account review; no sensitive data requests.",
                "A polite fictional IT support assistant.", "Training account review", "Review your account using {{TRAINING_LINK}}",
                List.of(new AiRequest.Message(scope, 1, true, "What is this training account review for?")));
        var result = new ValidatedAiClient(provider, provider, provider.model(), Clock.systemUTC()).generateReply(request);
        if (!result.accepted()) throw new IllegalStateException("Gemini check: " + result.disposition()
                + (result.failure() == null ? "" : " / " + result.failure()));
        System.out.println("Gemini check passed: generation and independent review accepted. No email sent.");
    }
}
