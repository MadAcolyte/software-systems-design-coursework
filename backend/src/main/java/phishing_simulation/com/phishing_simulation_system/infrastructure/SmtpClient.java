package phishing_simulation.com.phishing_simulation_system.infrastructure;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import phishing_simulation.com.phishing_simulation_system.service.messaging.EmailSender;

import java.util.Objects;
import java.util.Properties;

/** Optional SMTP adapter. Nothing is sent until this class is explicitly configured and used. */
// Integration entry points retained until the corresponding UI or provider is connected.
@SuppressWarnings("unused")
public class SmtpClient implements EmailSender {
    private final Session session;
    private final String fromAddress;

    public SmtpClient(String host, int port, String fromAddress, String username, String password) {
        if (host == null || host.isBlank() || host.indexOf('\r') >= 0 || host.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("SMTP host is required");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("SMTP port is invalid");
        }
        this.fromAddress = requireAddress(fromAddress, "Sender address");
        String login = Objects.requireNonNull(username, "SMTP username is required");
        String secret = Objects.requireNonNull(password, "SMTP password is required");
        if (login.isBlank() || secret.isBlank()) {
            throw new IllegalArgumentException("SMTP credentials are required");
        }

        Properties properties = smtpProperties(host, port);
        session = Session.getInstance(properties, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(login, secret);
            }
        });
    }

    private static Properties smtpProperties(String host, int port) {
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.host", host);
        properties.setProperty("mail.smtp.port", Integer.toString(port));
        properties.setProperty("mail.smtp.auth", "true");
        properties.setProperty("mail.smtp.starttls.enable", "true");
        properties.setProperty("mail.smtp.starttls.required", "true");
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        properties.setProperty("mail.smtp.connectiontimeout", "10000");
        properties.setProperty("mail.smtp.timeout", "10000");
        properties.setProperty("mail.smtp.writetimeout", "10000");
        return properties;
    }

    @Override
    public void send(String recipient, String subject, String htmlBody) {
        String to = requireAddress(recipient, "Recipient address");
        if (subject == null || subject.isBlank() || subject.indexOf('\r') >= 0 || subject.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Subject must be nonblank and single-line");
        }
        if (htmlBody == null || htmlBody.isBlank()) {
            throw new IllegalArgumentException("Email body is required");
        }
        try {
            MimeMessage message = new MimeMessage(session);
            message.setFrom(new InternetAddress(fromAddress, true));
            message.setRecipient(Message.RecipientType.TO, new InternetAddress(to, true));
            message.setSubject(subject, "UTF-8");
            message.setContent(htmlBody, "text/html; charset=UTF-8");
            Transport.send(message);
        } catch (MessagingException exception) {
            throw new IllegalStateException("SMTP delivery failed", exception);
        }
    }

    private static String requireAddress(String value, String label) {
        if (value == null || value.isBlank() || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new IllegalArgumentException(label + " is required and must be single-line");
        }
        try {
            new InternetAddress(value, true).validate();
        } catch (MessagingException exception) {
            throw new IllegalArgumentException(label + " is invalid", exception);
        }
        return value;
    }
}
