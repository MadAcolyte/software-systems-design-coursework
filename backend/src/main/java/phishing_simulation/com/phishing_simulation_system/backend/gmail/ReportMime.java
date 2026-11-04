package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.*;
import jakarta.mail.internet.*;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.*;

/**
 * Bounded, fail-closed parsing of attached original messages. Subjects are never evidence.
 */
public record ReportMime(String reporter, String messageId, String reason) {
    public static final Limits DEFAULT_LIMITS = new Limits(2_000_000, 10);

    public static ReportMime parse(String raw, Limits limits) {
        String reporter = null;
        try {
            if (raw == null || raw.length() > (long) limits.attachmentBytes() * 4)
                return new ReportMime(null, null, "SIZE_LIMIT");
            MimeMessage outer = message(Base64.getDecoder().decode(raw));
            if (outer.getHeader("From") == null || outer.getHeader("From").length != 1)
                throw new MessagingException("Invalid From");
            Address[] from = outer.getFrom();
            if (from == null || from.length != 1 || !(from[0] instanceof InternetAddress a))
                throw new MessagingException("Invalid From");
            a.validate();
            reporter = ReplyMime.normalize(a.getAddress());
            var ids = new ArrayList<String>();
            walk(outer, 0, limits, new int[]{0}, ids);
            if (ids.isEmpty()) return new ReportMime(reporter, null, "MISSING_ATTACHMENT");
            if (ids.size() != 1) return new ReportMime(reporter, null, "AMBIGUOUS_ATTACHMENTS");
            return new ReportMime(reporter, ids.getFirst(), null);
        } catch (Rejected rejected) {
            return new ReportMime(reporter, null, rejected.getMessage());
        } catch (Exception malformed) {
            return new ReportMime(reporter, null, "MALFORMED_MIME");
        }
    }

    /**
     * Used by the reply boundary to keep attached reports out of Gemini input.
     */
    public static boolean hasAttachment(String raw) throws Exception {
        return candidate(message(Base64.getDecoder().decode(raw)), 0);
    }

    private static boolean candidate(Part p, int depth) throws Exception {
        if (depth > 30) throw new MessagingException("Depth");
        if (attached(p)) return true;
        if (p.isMimeType("multipart/*")) {
            Multipart m = (Multipart) p.getContent();
            for (int i = 0; i < m.getCount(); i++) if (candidate(m.getBodyPart(i), depth + 1)) return true;
        }
        return false;
    }

    private static boolean attached(Part p) throws Exception {
        return p.isMimeType("message/rfc822") || p.getFileName() != null
                && p.getFileName().toLowerCase(Locale.ROOT).endsWith(".eml");
    }

    private static MimeMessage message(byte[] bytes) throws MessagingException {
        return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(bytes));
    }

    private static void walk(Part p, int depth, Limits limits, int[] parts, List<String> ids) throws Exception {
        if (depth > limits.depth()) throw new Rejected("DEPTH_LIMIT");
        if (++parts[0] > 100) throw new Rejected("PART_LIMIT");
        if (attached(p)) {
            byte[] bytes;
            // Jakarta Mail intentionally ignores transfer encoding on message/rfc822 by default.
            // Decode its raw body explicitly for the Gmail base64 attachment variant.
            InputStream decoded = p instanceof MimeBodyPart body && p.isMimeType("message/rfc822")
                    ? MimeUtility.decode(body.getRawInputStream(), body.getEncoding() == null ? "7bit" : body.getEncoding())
                    : p.getInputStream();
            try (InputStream input = decoded) {
                bytes = input.readNBytes(limits.attachmentBytes() + 1);
            }
            if (bytes.length > limits.attachmentBytes()) throw new Rejected("SIZE_LIMIT");
            MimeMessage embedded = message(bytes);
            String[] values = embedded.getHeader("Message-ID");
            if (values == null) throw new Rejected("MISSING_ID");
            if (values.length != 1) throw new Rejected("DUPLICATE_ID");
            String id = MimeUtility.unfold(values[0]).strip();
            if (id.length() > 512 || !id.matches("<[^<>\\s]+>")) throw new Rejected("INVALID_ID");
            ids.add(id);
            // Validate the entire attached MIME, including nested attachments and boundaries.
            validate(embedded, depth + 1, limits, parts);
        } else if (p.isMimeType("multipart/*")) {
            MimeMultipart m = (MimeMultipart) p.getContent();
            if (!m.isComplete()) throw new Rejected("MALFORMED_MIME");
            for (int i = 0; i < m.getCount(); i++) walk(m.getBodyPart(i), depth + 1, limits, parts, ids);
        } else validate(p, depth, limits, parts);
    }

    private static void validate(Part p, int depth, Limits limits, int[] parts) throws Exception {
        if (depth > limits.depth()) throw new Rejected("DEPTH_LIMIT");
        if (++parts[0] > 100) throw new Rejected("PART_LIMIT");
        if (p.isMimeType("multipart/*")) {
            MimeMultipart m = (MimeMultipart) p.getContent();
            if (!m.isComplete()) throw new Rejected("MALFORMED_MIME");
            for (int i = 0; i < m.getCount(); i++) validate(m.getBodyPart(i), depth + 1, limits, parts);
        } else if (p.isMimeType("message/rfc822")) {
            throw new Rejected("AMBIGUOUS_ATTACHMENTS");
        } else try (InputStream in = p.getInputStream()) {
            if (in.readNBytes(limits.attachmentBytes() + 1).length > limits.attachmentBytes())
                throw new Rejected("SIZE_LIMIT");
        }
    }

    public record Limits(int attachmentBytes, int depth) {
        public Limits {
            if (attachmentBytes < 1 || attachmentBytes > 20_000_000 || depth < 1 || depth > 30)
                throw new IllegalArgumentException("Invalid report MIME limits");
        }
    }

    private static final class Rejected extends Exception {
        Rejected(String reason) {
            super(reason);
        }
    }
}
