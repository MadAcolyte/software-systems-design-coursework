package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.MailboxWorkStore.Received;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.*;

/**
 * Raw MIME retains all headers and attachment bytes for task14/task18 correlation.
 */
public final class GmailInboundParser {
    private GmailInboundParser() {
    }

    public static Received parse(String mailbox, GmailTransport.Observed observed, Instant now) {
        return parse(Set.of(mailbox), observed, now);
    }

    public static Received parse(Set<String> mailboxes, GmailTransport.Observed observed, Instant now) {
        String raw = Base64.getEncoder().encodeToString(Objects.requireNonNull(observed.raw()));
        String labels = String.join(",", new TreeSet<>(observed.labels()));
        String sender = "unknown", subject = null, messageId = null, references = null, inReplyTo = null;
        String content = "", reason = "UNMATCHED", disposition = "REVIEW";
        try {
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(observed.raw()));
            Address[] from = message.getFrom();
            if (from == null || from.length != 1 || !(from[0] instanceof InternetAddress address))
                throw new MessagingException("Invalid sender");
            address.validate();
            sender = address.getAddress();
            messageId = one(message, "Message-ID");
            inReplyTo = one(message, "In-Reply-To");
            references = one(message, "References");
            if (messageId == null || !messageId.matches("<[^<>\\s]+>") || messageId.length() > 512
                    || inReplyTo != null && inReplyTo.length() > 512) throw new MessagingException("Invalid identity");
            subject = message.getSubject();
            content = text(message, 0);
            if (observed.labels().contains("SENT") || observed.labels().contains("DRAFT")
                    || mailboxes.stream().anyMatch(a -> a.equalsIgnoreCase(address.getAddress()))) {
                reason = "APPLICATION_OUTGOING";
                disposition = "IGNORED";
            } else if (automatic(message)) {
                reason = "AUTOMATIC_REPLY";
                disposition = "IGNORED";
            }
        } catch (Exception malformed) {
            reason = "MALFORMED_MIME";
            disposition = "REVIEW";
        }
        // Attachment-only reports can have no outer text. Preserve them for task18.
        return new Received(observed.id(), observed.threadId(), bounded(messageId, 512), references, bounded(sender, 320), subject,
                content, now, reason, raw, labels, bounded(inReplyTo, 512), disposition);
    }

    private static String bounded(String value, int max) {
        return value == null ? null : value.substring(0, Math.min(max, value.length()));
    }

    private static String one(MimeMessage message, String name) throws MessagingException {
        String[] values = message.getHeader(name);
        if (values == null) return null;
        if (values.length != 1) throw new MessagingException("Duplicate header");
        return MimeUtility.unfold(values[0]).strip();
    }

    private static boolean automatic(MimeMessage message) throws MessagingException {
        String submitted = one(message, "Auto-Submitted");
        String precedence = one(message, "Precedence");
        return message.isMimeType("multipart/report") || "<>".equals(one(message, "Return-Path"))
                || submitted != null && !submitted.split(";", 2)[0].strip().equalsIgnoreCase("no")
                || one(message, "X-Autoreply") != null || one(message, "X-Autorespond") != null
                || one(message, "X-Auto-Response-Suppress") != null
                || precedence != null && Set.of("auto", "bulk", "junk", "list").contains(precedence.toLowerCase(Locale.ROOT));
    }

    private static String text(Part part, int depth) throws Exception {
        if (depth > 30) throw new MessagingException("MIME nesting exceeded");
        if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null
                || part.isMimeType("message/rfc822")) return "";
        if (part.isMimeType("text/plain") || part.isMimeType("text/html")) return (String) part.getContent();
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < multipart.getCount(); i++) {
                String value = text(multipart.getBodyPart(i), depth + 1);
                if (!value.isBlank()) {
                    if (part.isMimeType("multipart/alternative")) return value;
                    if (!result.isEmpty()) result.append("\n");
                    result.append(value);
                }
            }
            return result.toString();
        }
        return "";
    }
}
