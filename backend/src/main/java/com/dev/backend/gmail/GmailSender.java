package com.dev.backend.gmail;

import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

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
     * No automatic retries: after a network failure, Gmail may already have accepted the message.
     */
    public String send(Long organizationId, String sender, String recipient, String subject, String bodyHtml) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        Message message = createMessage(sender, recipient, subject, bodyHtml);
        String accessToken = tokens.getAccessToken(organizationId);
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
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Gmail sending failed; delivery status may be unknown");
        }
        if (sent == null || sent.getId() == null || sent.getId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Gmail did not confirm message sending; do not retry automatically");
        }
        return sent.getId();
    }

    private Message createMessage(String sender, String recipient, String subject, String bodyHtml) {
        requireHeader(sender);
        requireHeader(recipient);
        requireHeader(subject);
        if (bodyHtml == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email HTML body is required");
        }
        try {
            MimeMessage email = new MimeMessage(Session.getInstance(new Properties()));
            email.setFrom(singleAddress(sender));
            email.setRecipient(jakarta.mail.Message.RecipientType.TO, singleAddress(recipient));
            email.setSubject(subject, "UTF-8");
            email.setText(bodyHtml, "UTF-8", "html");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            email.writeTo(output);
            return new Message().setRaw(Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray()));
        } catch (AddressException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid sender and one recipient are required");
        } catch (MessagingException | IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Email could not be prepared");
        }
    }

    private InternetAddress singleAddress(String value) throws AddressException {
        InternetAddress address = new InternetAddress(value, true);
        address.validate();
        if (address.isGroup()) {
            throw new AddressException("Address groups are not supported");
        }
        return address;
    }

    private void requireHeader(String value) {
        // Reject injected headers while allowing multiline HTML in the body.
        if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email headers must be single-line values");
        }
    }
}
