package com.dev.backend.gmail;

import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.InboxReadException;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.Thread;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.ArrayList;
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
        // The thread reader keeps only the new text, so the persuasion prompt is not fed quoted history.
        return new IncomingEmail(
                message.getThreadId(),
                GmailMessages.header(message, "Message-ID"),
                GmailMessages.senderEmail(message),
                GmailMessages.stripQuotedReply(GmailMessages.plainText(message)));
    }
}
