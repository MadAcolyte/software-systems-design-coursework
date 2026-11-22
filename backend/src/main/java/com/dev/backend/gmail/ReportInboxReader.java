package com.dev.backend.gmail;

import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.InboxReadException;
import com.google.api.client.googleapis.json.GoogleJsonResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads recent inbox messages from the organization's reports mailbox (REPORTS connection), so a
 * forwarded phishing email can be matched to the participant who reported it. Unlike the thread
 * reader it keeps the full body, since the forwarded original is what we match against.
 */
@Service
public class ReportInboxReader {
    private static final String AUTHENTICATED_USER = "me";
    private static final String INBOX_QUERY = "in:inbox";
    private static final long MAX_REPORTS = 25;
    private static final String NO_GMAIL_ACCESS = "Gmail access could not be obtained for this organization";

    private final GmailTokenService tokens;
    private final HttpTransport transport;

    @Autowired
    public ReportInboxReader(GmailTokenService tokens) {
        this(tokens, new NetHttpTransport());
    }

    ReportInboxReader(GmailTokenService tokens, HttpTransport transport) {
        this.tokens = tokens;
        this.transport = transport;
    }

    /**
     * @throws InboxReadException if access could not be obtained or Gmail did not answer
     */
    public List<IncomingEmail> readReports(Long organizationId) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        Gmail gmail = GmailClients.create(transport, obtainAccessToken(organizationId));
        List<IncomingEmail> reports = new ArrayList<>();
        for (Message summary : listInbox(gmail)) {
            reports.add(toIncomingEmail(fetch(gmail, summary.getId())));
        }
        return reports;
    }

    private String obtainAccessToken(Long organizationId) {
        try {
            return tokens.getAccessToken(organizationId, GmailConnectionPurpose.REPORTS);
        } catch (ResponseStatusException exception) {
            throw new InboxReadException(NO_GMAIL_ACCESS + ": " + exception.getReason());
        } catch (RuntimeException exception) {
            throw new InboxReadException(NO_GMAIL_ACCESS + " (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private static List<Message> listInbox(Gmail gmail) {
        try {
            ListMessagesResponse response = gmail.users().messages().list(AUTHENTICATED_USER)
                    .setQ(INBOX_QUERY).setMaxResults(MAX_REPORTS).execute();
            return response.getMessages() == null ? List.of() : response.getMessages();
        } catch (GoogleJsonResponseException exception) {
            throw new InboxReadException("Gmail inbox list failed (HTTP " + exception.getStatusCode() + ")");
        } catch (IOException exception) {
            throw new InboxReadException("Gmail inbox list failed (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private static Message fetch(Gmail gmail, String messageId) {
        try {
            return gmail.users().messages().get(AUTHENTICATED_USER, messageId).setFormat("full").execute();
        } catch (GoogleJsonResponseException exception) {
            throw new InboxReadException("Gmail message read failed (HTTP " + exception.getStatusCode() + ")");
        } catch (IOException exception) {
            throw new InboxReadException("Gmail message read failed (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private static IncomingEmail toIncomingEmail(Message message) {
        return new IncomingEmail(
                message.getThreadId(),
                GmailMessages.header(message, "Message-ID"),
                GmailMessages.senderEmail(message),
                GmailMessages.plainText(message));
    }
}
