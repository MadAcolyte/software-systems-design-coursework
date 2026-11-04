package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.MailboxWorkStore;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.ReplyIngestion;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.ReportIngestion;

import java.time.Clock;
import java.util.List;

/**
 * Each configured account has its own OAuth credentials, worker and durable cursor.
 */
@Configuration
@Profile("mvp & gmail-inbound")
public class GmailInboundConfiguration {
    static GmailInboundPoller.Mailbox account(String address, OAuthGmailTransport transport) {
        return new GmailInboundPoller.Mailbox(address, cursor -> {
            if (!address.equalsIgnoreCase(transport.mailbox()))
                throw new IllegalStateException("OAuth mailbox does not match configured account");
            return transport.sync(cursor);
        });
    }

    private static String address(String value) {
        OutgoingMime.address(value);
        // Preserve task12's configured mailbox identity so both directions share one key namespace.
        return value;
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    GmailInboundPoller gmailInboundPoller(MailboxWorkStore store, Environment env, Clock clock, JpaUnitOfWork transactions) {
        String sender = address(env.getRequiredProperty("GMAIL_SENDER"));
        String reporter = address(env.getRequiredProperty("GMAIL_REPORTER"));
        String clientId = env.getRequiredProperty("GMAIL_CLIENT_ID");
        String secret = env.getRequiredProperty("GMAIL_CLIENT_SECRET");
        var reportLimits = new ReportMime.Limits(env.getProperty("REPORT_ATTACHMENT_MAX_BYTES", Integer.class, 2_000_000),
                env.getProperty("REPORT_MIME_MAX_DEPTH", Integer.class, 10));
        return new GmailInboundPoller(store, List.of(
                account(sender, new OAuthGmailTransport(clientId, secret, env.getRequiredProperty("GMAIL_SENDER_REFRESH_TOKEN"), clock)),
                account(reporter, new OAuthGmailTransport(clientId, secret, env.getRequiredProperty("GMAIL_REPORT_REFRESH_TOKEN"), clock))), clock,
                mailbox -> {
                    if (mailbox.equals(sender)) new ReplyIngestion(transactions, clock).processMailbox(mailbox);
                    if (mailbox.equals(reporter))
                        new ReportIngestion(transactions, clock, reportLimits).processMailbox(mailbox);
                });
    }

    @Bean
    MailboxWorkStore mailboxWorkStore(JpaUnitOfWork transactions) {
        return new MailboxWorkStore(transactions);
    }
}
