package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Objects;
import java.util.Properties;

/**
 * Successful POST proves acceptance. A failed metadata read never converts it into failure.
 */
public final class GmailApiSender implements GmailSender {
    private final GmailTransport transport;

    public GmailApiSender(GmailTransport transport) {
        this.transport = Objects.requireNonNull(transport);
    }

    static MimeMessage parse(byte[] raw) throws MessagingException {
        return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(raw));
    }

    static String canonicalBody(MimeMessage message) throws MessagingException, IOException {
        return ((String) message.getContent()).replace("\r\n", "\n").replaceAll("\\n+$", "");
    }

    static String one(MimeMessage mime, String name) throws MessagingException {
        String[] values = mime.getHeader(name);
        if (values == null) return null;
        if (values.length != 1) throw new IllegalArgumentException("Duplicate correlation header");
        return MimeUtility.unfold(values[0]).strip().replaceAll("\\s+", " ");
    }

    static boolean singleAddress(Address[] values, String expected) {
        return values != null && values.length == 1 && values[0] instanceof InternetAddress address
                && expected.equalsIgnoreCase(address.getAddress());
    }

    @Override
    public Receipt send(Request request) throws Failure {
        byte[] raw;
        MimeMessage outgoing;
        try {
            OutgoingMime.address(request.mailboxId());
            OutgoingMime.address(request.recipient());
            OutgoingMime.messageId(request.messageId());
            raw = Base64.getDecoder().decode(request.mimeBase64());
            outgoing = parse(raw);
            if (!request.mailboxId().equalsIgnoreCase(transport.mailbox())
                    || !singleAddress(outgoing.getFrom(), request.mailboxId())
                    || !singleAddress(outgoing.getRecipients(Message.RecipientType.TO), request.recipient())
                    || outgoing.getRecipients(Message.RecipientType.CC) != null || outgoing.getRecipients(Message.RecipientType.BCC) != null
                    || !Objects.equals(request.messageId(), one(outgoing, "Message-ID"))
                    || !Objects.equals(request.inReplyTo(), one(outgoing, "In-Reply-To"))
                    || !Objects.equals(request.references(), one(outgoing, "References")))
                throw new IllegalArgumentException("MIME identity does not match persisted request");
        } catch (Exception beforeSend) {
            throw new Failure(FailureKind.CONFIRMED_FAILURE, "Gmail preflight failed; nothing sent");
        }
        GmailTransport.Accepted accepted;
        try {
            accepted = transport.send(raw, request.threadId());
            OutgoingMime.header(accepted.id());
            OutgoingMime.header(accepted.threadId());
        } catch (GmailTransport.Rejected rejected) {
            throw new Failure(FailureKind.CONFIRMED_FAILURE, "Gmail rejected the send");
        } catch (Exception unknown) {
            throw new Failure(FailureKind.UNCERTAIN, "Gmail send acceptance unknown");
        }
        String observedId = null;
        try {
            var observed = transport.fetch(accepted.id());
            var actual = parse(observed.raw());
            String candidate = one(actual, "Message-ID");
            OutgoingMime.messageId(candidate);
            if (accepted.id().equals(observed.id()) && accepted.threadId().equals(observed.threadId())
                    && observed.labels().contains("SENT") && singleAddress(actual.getFrom(), request.mailboxId())
                    && singleAddress(actual.getRecipients(Message.RecipientType.TO), request.recipient())
                    && actual.getRecipients(Message.RecipientType.CC) == null && actual.getRecipients(Message.RecipientType.BCC) == null
                    && actual.isMimeType("text/plain") && Objects.equals(outgoing.getSubject(), actual.getSubject())
                    && canonicalBody(outgoing).equals(canonicalBody(actual))
                    && Objects.equals(request.inReplyTo(), one(actual, "In-Reply-To"))
                    && Objects.equals(request.references(), one(actual, "References"))) observedId = candidate;
        } catch (Exception unavailable) { /* Acceptance remains true; task20 can recover metadata. */ }
        return new Receipt(request.mailboxId(), accepted.id(), accepted.threadId(), observedId);
    }
}
