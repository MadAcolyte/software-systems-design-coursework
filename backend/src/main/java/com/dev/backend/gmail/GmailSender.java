package com.dev.backend.gmail;

import com.dev.backend.email.DeliveryOutcomeUnknownException;
import com.dev.backend.email.EmailAddresses;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Properties;

@Service
public class GmailSender {
    private final GmailTokenService tokens;
    private final HttpTransport transport;

    @Autowired
    public GmailSender(GmailTokenService tokens) {
        this(tokens, new NetHttpTransport());
    }

    GmailSender(GmailTokenService tokens, HttpTransport transport) {
        this.tokens = tokens;
        this.transport = transport;
    }

    /**
     * Sends one UTF-8 HTML email and returns Gmail's message ID (acceptance, not delivery confirmation).
     * The caller must authorize the organization; sender must be its connected account or a verified alias.
     *
     * @throws MessageNotSentException if sending stopped before Gmail was called
     * @throws DeliveryOutcomeUnknownException if Gmail was called but did not confirm; never retry automatically
     */
    public String send(Long organizationId, OutgoingEmail email) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        Message message = createMessage(email);
        String accessToken = obtainAccessToken(organizationId);
        Gmail gmail = new Gmail.Builder(transport, GsonFactory.getDefaultInstance(), request -> {
            request.getHeaders().setAuthorization("Bearer " + accessToken);
            GmailRequestSettings.apply(request);
            request.setFollowRedirects(false);
        }).setApplicationName("Phishing").build();
        Message sent;
        try {
            sent = gmail.users().messages().send("me", message).execute();
        } catch (IOException exception) {
            // Provider errors can contain tokens or email content; never expose or chain them.
            throw new DeliveryOutcomeUnknownException("Gmail sending failed; delivery status may be unknown");
        }
        if (sent == null || sent.getId() == null || sent.getId().isBlank()) {
            throw new DeliveryOutcomeUnknownException("Gmail did not confirm message sending; do not retry automatically");
        }
        return sent.getId();
    }

    private String obtainAccessToken(Long organizationId) {
        try {
            return tokens.getAccessToken(organizationId);
        } catch (RuntimeException exception) {
            // Token errors can contain credentials; never chain them. Nothing has been sent yet.
            throw new MessageNotSentException("Gmail access could not be obtained for this organization");
        }
    }

    private Message createMessage(OutgoingEmail email) {
        requireHeader(email.sender());
        requireHeader(email.recipient());
        requireHeader(email.subject());
        if (email.bodyHtml() == null) {
            throw new MessageNotSentException("Email HTML body is required");
        }
        try {
            MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
            mime.setFrom(EmailAddresses.parseSingle(email.sender()));
            mime.setRecipient(jakarta.mail.Message.RecipientType.TO, EmailAddresses.parseSingle(email.recipient()));
            mime.setSubject(email.subject(), "UTF-8");
            mime.setText(email.bodyHtml(), "UTF-8", "html");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            mime.writeTo(output);
            return new Message().setRaw(Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray()));
        } catch (AddressException exception) {
            throw new MessageNotSentException("A valid sender and one recipient are required");
        } catch (MessagingException | IOException exception) {
            throw new MessageNotSentException("Email could not be prepared");
        }
    }

    private void requireHeader(String value) {
        // Reject injected headers while allowing multiline HTML in the body.
        if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new MessageNotSentException("Email headers must be single-line values");
        }
    }
}
