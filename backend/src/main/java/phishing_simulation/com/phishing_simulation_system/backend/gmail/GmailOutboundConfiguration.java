package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;

import java.time.Clock;

/**
 * Explicit opt-in; never starts a scheduler or falls back to SMTP.
 */
@Configuration
@Profile("mvp & gmail-outbound")
public class GmailOutboundConfiguration {
    @Bean
    GmailTransport gmailOutboundTransport(Environment env, Clock clock) {
        return new OAuthGmailTransport(env.getRequiredProperty("GMAIL_CLIENT_ID"),
                env.getRequiredProperty("GMAIL_CLIENT_SECRET"), env.getRequiredProperty("GMAIL_SENDER_REFRESH_TOKEN"), clock);
    }

    @Bean
    GmailSender gmailSender(GmailTransport transport) {
        return new GmailApiSender(transport);
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    GmailReconciler gmailReconciler(JpaUnitOfWork tx, GmailTransport transport, Clock clock) {
        return new GmailReconciler(new phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkRecoveryStore(tx), transport, clock);
    }

    @Bean
    GmailOutboundService gmailOutboundService(JpaUnitOfWork tx, DurableWorkRepository jobs, Clock clock,
                                              GmailSender sender, Environment env) {
        return new GmailOutboundService(tx, jobs, clock, sender, env.getRequiredProperty("GMAIL_SENDER"),
                env.getProperty("MVP_TRACKING_BASE_URL", "http://localhost:8080"));
    }
}
