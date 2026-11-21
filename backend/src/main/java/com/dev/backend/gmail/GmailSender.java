package com.dev.backend.gmail;

import com.dev.backend.email.DeliveryOutcomeUnknownException;
import com.dev.backend.email.EmailAddresses;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
import com.google.api.client.googleapis.json.GoogleJsonError;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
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
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Properties;

@Service
public class GmailSender {
    private static final String AUTHENTICATED_USER = "me";
    private static final String UTF_8 = "UTF-8";
    private static final String NO_GMAIL_ACCESS = "Gmail access could not be obtained for this organization";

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
     * Sends one UTF-8 HTML email and returns Gmail's message and thread IDs (acceptance, not delivery
     * confirmation). When the email carries a thread ID, it is placed inside that existing Gmail thread.
     * The caller must authorize the organization; sender must be its connected account or a verified alias.
     *
     * @throws MessageNotSentException if sending stopped before Gmail was called
     * @throws DeliveryOutcomeUnknownException if Gmail was called but did not confirm; never retry automatically
     */
    public SentMessage send(Long organizationId, OutgoingEmail email) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        Message message = createMessage(email);
        Gmail gmail = createClient(obtainAccessToken(organizationId));

        Message sent = execute(gmail, message);
        return requireSent(sent);
    }

    // ---- Before Gmail is called: failures mean nothing was sent ----

    private Message createMessage(OutgoingEmail email) {
        requireSendable(email);
        try {
            Message message = new Message().setRaw(encode(toMime(email)));
            // A thread ID associates the reply with an existing conversation; Gmail still needs the
            // In-Reply-To/References headers (set in toMime) to match that thread.
            if (email.threadId() != null) {
                message.setThreadId(email.threadId());
            }
            return message;
        } catch (AddressException exception) {
            throw new MessageNotSentException("A valid sender and one recipient are required");
        } catch (MessagingException | IOException exception) {
            throw new MessageNotSentException("Email could not be prepared");
        }
    }

    private void requireSendable(OutgoingEmail email) {
        requireHeader(email.sender());
        requireHeader(email.recipient());
        requireHeader(email.subject());
        if (email.inReplyToMessageId() != null) {
            requireHeader(email.inReplyToMessageId());
        }
        if (email.bodyHtml() == null) {
            throw new MessageNotSentException("Email HTML body is required");
        }
    }

    private void requireHeader(String value) {
        // Reject injected headers while allowing multiline HTML in the body.
        if (value == null || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new MessageNotSentException("Email headers must be single-line values");
        }
    }

    private static MimeMessage toMime(OutgoingEmail email) throws MessagingException {
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
        mime.setFrom(EmailAddresses.parseSingle(email.sender()));
        mime.setRecipient(jakarta.mail.Message.RecipientType.TO, EmailAddresses.parseSingle(email.recipient()));
        mime.setSubject(email.subject(), UTF_8);
        if (email.inReplyToMessageId() != null) {
            // The RFC Message-ID of the recipient's reply, so mail clients and Gmail thread the answer.
            mime.setHeader("In-Reply-To", email.inReplyToMessageId());
            mime.setHeader("References", email.inReplyToMessageId());
        }
        mime.setText(email.bodyHtml(), UTF_8, "html");
        return mime;
    }

    /** Gmail expects the raw RFC 822 message as unpadded base64url. */
    private static String encode(MimeMessage mime) throws MessagingException, IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        mime.writeTo(output);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(output.toByteArray());
    }

    private String obtainAccessToken(Long organizationId) {
        // Token errors can contain credentials; never chain them. Nothing has been sent yet.
        try {
            return tokens.getAccessToken(organizationId);
        } catch (ResponseStatusException exception) {
            // GmailTokenService writes these reasons itself, so they hold no credentials.
            throw new MessageNotSentException(NO_GMAIL_ACCESS + ": " + exception.getReason());
        } catch (RuntimeException exception) {
            // For example, the refresh token cannot be decrypted after the encryption key changed.
            throw new MessageNotSentException(NO_GMAIL_ACCESS + " (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private Gmail createClient(String accessToken) {
        return new Gmail.Builder(transport, GsonFactory.getDefaultInstance(), request -> {
            request.getHeaders().setAuthorization("Bearer " + accessToken);
            GmailRequestSettings.apply(request);
            request.setFollowRedirects(false);
        }).setApplicationName("Phishing").build();
    }

    // ---- After Gmail is called: failures mean the outcome is unknown ----

    private static Message execute(Gmail gmail, Message message) {
        // Provider errors can contain tokens or email content; keep only the status and error reason.
        try {
            return gmail.users().messages().send(AUTHENTICATED_USER, message).execute();
        } catch (GoogleJsonResponseException exception) {
            throw new DeliveryOutcomeUnknownException("Gmail sending failed (HTTP " + exception.getStatusCode() + ")"
                    + GoogleErrorCodes.suffix(firstErrorReason(exception)) + "; delivery status may be unknown");
        } catch (IOException exception) {
            throw new DeliveryOutcomeUnknownException("Gmail sending failed ("
                    + exception.getClass().getSimpleName() + "); delivery status may be unknown");
        }
    }

    private static String firstErrorReason(GoogleJsonResponseException exception) {
        GoogleJsonError details = exception.getDetails();
        if (details == null || details.getErrors() == null || details.getErrors().isEmpty()) {
            return null;
        }
        return details.getErrors().getFirst().getReason();
    }

    private static SentMessage requireSent(Message sent) {
        if (sent == null || sent.getId() == null || sent.getId().isBlank()) {
            throw new DeliveryOutcomeUnknownException("Gmail did not confirm message sending; do not retry automatically");
        }
        return new SentMessage(sent.getId(), sent.getThreadId());
    }
}
