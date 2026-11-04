package phishing_simulation.com.phishing_simulation_system.backend.gemini;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.ai.AiClient;
import phishing_simulation.com.phishing_simulation_system.ai.ValidatedAiClient;
import phishing_simulation.com.phishing_simulation_system.backend.gmail.GmailOutboundService;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.messaging.ChatbotService;

import java.time.Clock;

@Configuration
@Profile("mvp & gemini")
public class GeminiConfiguration {
    @Bean
    GeminiProvider geminiProvider(Environment env) {
        return new GeminiProvider(env.getProperty("GEMINI_API_KEY"), env.getProperty("GEMINI_MODEL"));
    }

    @Bean
    @Profile("gmail-outbound")
    ChatbotService chatbotService(
            AiClient client, Clock clock,
            DurableWorkRepository work,
            JpaUnitOfWork tx,
            GmailOutboundService outbound) {
        return new ChatbotService(
                client, clock, work, outbound::dispatch, tx::requireOutsideTransaction, point -> {
        });
    }

    @Bean
    AiClient aiClient(GeminiProvider provider, Clock clock) {
        return new ValidatedAiClient(provider, provider, provider.model(), clock);
    }
}
