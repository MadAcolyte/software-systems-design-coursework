package com.dev.backend.gmail;

import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.InboxReadException;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import com.google.api.services.gmail.model.Thread;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * Reads the messages of one Gmail thread so a recipient's reply can be found. Isolates every Gmail
 * read detail: authentication, the thread request, and turning a MIME message into plain text.
 * The caller filters which messages are the target's and skips ones already handled.
 */
@Service
public class GmailThreadReader {
    private static final String AUTHENTICATED_USER = "me";
    private static final String NO_GMAIL_ACCESS = "Gmail access could not be obtained for this organization";

    private final GmailTokenService tokens;
    private final HttpTransport transport;

    @Autowired
    public GmailThreadReader(GmailTokenService tokens) {
        this(tokens, new NetHttpTransport());
    }

    GmailThreadReader(GmailTokenService tokens, HttpTransport transport) {
        this.tokens = tokens;
        this.transport = transport;
    }

    /**
     * Returns every message in the thread, oldest first (our sent mail and any replies).
     *
     * @throws InboxReadException if access could not be obtained or Gmail did not answer
     */
    public List<IncomingEmail> readThread(Long organizationId, String threadId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        if (threadId == null || threadId.isBlank()) {
            throw new IllegalArgumentException("Thread ID is required");
        }
        Gmail gmail = GmailClients.create(transport, obtainAccessToken(organizationId));
        return toIncomingEmails(fetch(gmail, threadId));
    }

    private String obtainAccessToken(Long organizationId) {
        // GmailTokenService writes its own reasons, so they hold no credentials; never chain them.
        try {
            return tokens.getAccessToken(organizationId);
        } catch (ResponseStatusException exception) {
            throw new InboxReadException(NO_GMAIL_ACCESS + ": " + exception.getReason());
        } catch (RuntimeException exception) {
            throw new InboxReadException(NO_GMAIL_ACCESS + " (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private static Thread fetch(Gmail gmail, String threadId) {
        // Provider errors can contain tokens or email content; keep only the status code.
        try {
            return gmail.users().threads().get(AUTHENTICATED_USER, threadId).setFormat("full").execute();
        } catch (GoogleJsonResponseException exception) {
            throw new InboxReadException("Gmail thread read failed (HTTP " + exception.getStatusCode() + ")");
        } catch (IOException exception) {
            throw new InboxReadException("Gmail thread read failed (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private static List<IncomingEmail> toIncomingEmails(Thread thread) {
        if (thread == null || thread.getMessages() == null) {
            return List.of();
        }
        List<IncomingEmail> emails = new ArrayList<>();
        for (Message message : thread.getMessages()) {
            emails.add(toIncomingEmail(message));
        }
        return emails;
    }

    private static IncomingEmail toIncomingEmail(Message message) {
        MessagePart payload = message.getPayload();
        return new IncomingEmail(
                message.getThreadId(),
                header(payload, "Message-ID"),
                senderEmail(header(payload, "From")),
                bodyText(message));
    }

    private static String header(MessagePart payload, String name) {
        if (payload == null || payload.getHeaders() == null) {
            return null;
        }
        return payload.getHeaders().stream()
                .filter(header -> name.equalsIgnoreCase(header.getName()))
                .map(MessagePartHeader::getValue)
                .findFirst()
                .orElse(null);
    }

    private static String senderEmail(String fromHeader) {
        if (fromHeader == null) {
            return null;
        }
        try {
            InternetAddress[] parsed = InternetAddress.parse(fromHeader);
            return parsed.length > 0 ? parsed[0].getAddress() : fromHeader;
        } catch (AddressException exception) {
            return fromHeader;
        }
    }

    private static String bodyText(Message message) {
        String plain = findPlainText(message.getPayload());
        if (plain != null && !plain.isBlank()) {
            return stripQuotedReply(plain);
        }
        return message.getSnippet();
    }

    private static String findPlainText(MessagePart part) {
        if (part == null) {
            return null;
        }
        if (part.getMimeType() != null && part.getMimeType().startsWith("text/plain")
                && part.getBody() != null && part.getBody().getData() != null) {
            return new String(Base64.getUrlDecoder().decode(part.getBody().getData()), StandardCharsets.UTF_8);
        }
        if (part.getParts() != null) {
            for (MessagePart child : part.getParts()) {
                String found = findPlainText(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Keeps only the new text, dropping the quoted history mail clients append under the reply. */
    private static String stripQuotedReply(String body) {
        StringBuilder kept = new StringBuilder();
        for (String line : body.split("\n", -1)) {
            String trimmed = line.strip();
            if (trimmed.startsWith(">")) {
                continue;
            }
            if (trimmed.matches("On .*wrote:")) {
                break;
            }
            kept.append(line).append('\n');
        }
        return kept.toString().strip();
    }
}
