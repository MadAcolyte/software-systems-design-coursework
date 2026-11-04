package phishing_simulation.com.phishing_simulation_system.backend.gemini;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.ai.*;

import java.time.Clock;

/**
 * Explicit local rehearsal only; no HTTP switch or global provider replacement.
 */
@Configuration
@Profile("mvp & gemini & demo-ai-fault")
public class DemoAiFaultConfiguration {
    @Bean
    @Primary
    AiClient demoAiClient(@Qualifier("aiClient") AiClient real, Clock clock, Environment env) {
        long resultId = Long.parseLong(env.getRequiredProperty("MVP_DEMO_AI_FAULT_RESULT_ID"));
        if (resultId <= 0) throw new IllegalArgumentException("A positive demo result ID is required");
        var failed = new ValidatedAiClient(request -> {
            throw new ProviderFailure(ProviderFailure.Kind.UNAVAILABLE);
        }, (request, text) -> {
            throw new AssertionError("Fault must stop before review");
        },
                "demo-controlled-fault", clock);
        return new AiClient() {
            @Override
            public String model() {
                return real.model();
            }

            @Override
            public AiAttempt generateReply(AiRequest request) {
                return request.scope().simulationId() == resultId
                        ? failed.generateReply(request) : real.generateReply(request);
            }
        };
    }
}
