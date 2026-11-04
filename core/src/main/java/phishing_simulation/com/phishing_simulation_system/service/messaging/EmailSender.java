package phishing_simulation.com.phishing_simulation_system.service.messaging;

/**
 * Deferred legacy transport. The durable MVP uses the receipt-bearing {@link GmailSender} extension.
 */
@FunctionalInterface
public interface EmailSender {
    void send(String recipient, String subject, String htmlBody);
}
