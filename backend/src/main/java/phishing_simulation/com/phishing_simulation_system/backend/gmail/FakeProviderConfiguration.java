package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.ai.AiClient;
import phishing_simulation.com.phishing_simulation_system.ai.AiReviewer;
import phishing_simulation.com.phishing_simulation_system.ai.ValidatedAiClient;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.messaging.ChatbotService;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;

import java.time.Clock;

/**
 * Explicit local test profile. Receipts are synthetic; no provider network access.
 */
@Configuration
@Profile("mvp & fake-providers & !gmail-outbound & !gmail-inbound & !gemini")
public class FakeProviderConfiguration {
    @Bean
    GmailSender fakeSender() {
        return request -> new GmailSender.Receipt(request.mailboxId(), "fake-" + request.messageId(),
                request.threadId() == null ? "fake-thread-" + request.messageId() : request.threadId(), request.messageId());
    }

    @Bean
    GmailOutboundService fakeOutbound(JpaUnitOfWork tx, DurableWorkRepository jobs, Clock clock,
                                      GmailSender sender, Environment env) {
        return new GmailOutboundService(tx, jobs, clock, sender, "sender@example.invalid",
                env.getRequiredProperty("MVP_TRACKING_BASE_URL"));
    }

    @Bean
    AiClient fakeAi(Clock clock) {
        return new ValidatedAiClient(request -> "This is a local training simulation. {{TRAINING_LINK}}",
                (request, candidate) -> new AiReviewer.Review(true, true, true, "APPROVED"), "fake-local", clock);
    }

    @Bean
    ChatbotService fakeChatbot(AiClient client, Clock clock, DurableWorkRepository jobs,
                               JpaUnitOfWork tx, GmailOutboundService outbound) {
        return new ChatbotService(client, clock, jobs, outbound::dispatch, tx::requireOutsideTransaction, point -> {
        });
    }
}
