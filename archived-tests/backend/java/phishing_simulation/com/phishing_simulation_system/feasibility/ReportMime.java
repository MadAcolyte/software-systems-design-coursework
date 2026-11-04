package phishing_simulation.com.phishing_simulation_system.feasibility;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Feasibility-only MIME extraction. No subject or body-text correlation. */
public final class ReportMime {
    private static final Pattern ID = Pattern.compile("<[^<>\\s@]+@[^<>\\s@]+>");
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    public record Report(String reporter, List<String> embeddedIds) {
        public boolean correlates(String participant, String sentId) {
            return reporter.equalsIgnoreCase(participant) && embeddedIds.contains(sentId);
        }
    }
    static MimeMessage parse(byte[] bytes) throws MessagingException {
        if (bytes.length > MAX_BYTES) throw new MessagingException("MIME exceeds 2 MiB proof limit");
        return new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(bytes));
    }
    static String header(Part part, String name) throws MessagingException {
        String[] values = part.getHeader(name);
        return values == null ? "" : String.join(" ", values);
    }
    static String messageId(Part part) throws MessagingException {
        String id = header(part, "Message-ID").trim();
        if (!ID.matcher(id).matches()) throw new MessagingException("Missing or malformed Message-ID");
        return id;
    }
    static String sender(MimeMessage message) throws MessagingException {
        Address[] from = message.getFrom();
        if (from == null || from.length != 1 || !(from[0] instanceof InternetAddress address))
            throw new MessagingException("Exactly one outer reporter required");
        address.validate();
        return address.getAddress();
    }
    public static Report extract(byte[] bytes) throws Exception {
        MimeMessage outer = parse(bytes);
        List<String> ids = new ArrayList<>();
        walk(outer, ids, 0, new int[]{0});
        if (ids.isEmpty()) throw new MessagingException("No attached email");
        return new Report(sender(outer), List.copyOf(ids));
    }
    private static void walk(Part part, List<String> ids, int depth, int[] count) throws Exception {
        if (depth > 12 || ++count[0] > 100) throw new MessagingException("MIME structure exceeds proof limits");
        if (part.isMimeType("multipart/*")) {
            if (!(part.getContent() instanceof Multipart multi)) throw new MessagingException("Invalid multipart");
            for (int i = 0; i < multi.getCount(); i++) walk(multi.getBodyPart(i), ids, depth + 1, count);
        } else if (depth > 0 && (part.isMimeType("message/rfc822")
                || (part.getFileName() != null && part.getFileName().toLowerCase(Locale.ROOT).endsWith(".eml")))) {
            MimeMessage embedded;
            if (part.isMimeType("message/rfc822") && part.getContent() instanceof MimeMessage nested) {
                embedded = nested;
            } else {
                try (InputStream stream = part.getInputStream()) {
                    byte[] raw = stream.readNBytes(MAX_BYTES + 1);
                    embedded = parse(raw);
                }
            }
            ids.add(messageId(embedded));
        }
    }
    /** Rebuild a shareable fixture: retain structure/IDs, replace all addresses, text and other headers. */
    static byte[] sanitize(byte[] raw) throws Exception {
        MimeMessage clean = sanitizedMessage();
        copySafe(parse(raw), clean);
        clean.saveChanges();
        // saveChanges generates an ID; restore the pseudonymized original afterward.
        String originalId = header(parse(raw), "Message-ID");
        if (!originalId.isEmpty()) clean.setHeader("Message-ID", aliasId(originalId));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        clean.writeTo(out);
        return out.toByteArray();
    }
    private static void copySafe(Part source, Part target) throws Exception {
        for (String name : List.of("Message-ID", "In-Reply-To", "References")) {
            String value = header(source, name);
            if (!value.isEmpty()) {
                var matcher = ID.matcher(value);
                List<String> safe = new ArrayList<>();
                while (matcher.find()) safe.add(aliasId(matcher.group()));
                if (!safe.isEmpty()) target.setHeader(name, String.join(" ", safe));
            }
        }
        if (!header(source, "From").isEmpty()) target.setHeader("From", "participant@example.invalid");
        if (!header(source, "To").isEmpty()) target.setHeader("To", "mailbox@example.invalid");
        target.setHeader("Subject", "Sanitized feasibility fixture");
        if (source.isMimeType("multipart/*")) {
            Multipart input = (Multipart) source.getContent();
            MimeMultipart output = new MimeMultipart(new ContentType(source.getContentType()).getSubType());
            for (int i = 0; i < input.getCount(); i++) {
                MimeBodyPart child = new MimeBodyPart();
                copySafe(input.getBodyPart(i), child);
                output.addBodyPart(child);
            }
            target.setContent(output);
        } else if (source.isMimeType("message/rfc822")) {
            MimeMessage nested = sanitizedMessage();
            copySafe((Part) source.getContent(), nested);
            target.setContent(nested, "message/rfc822");
            target.setDisposition(Part.ATTACHMENT);
            target.setFileName("attached.eml");
        } else if (source.getFileName() != null && source.getFileName().toLowerCase(Locale.ROOT).endsWith(".eml")) {
            byte[] nested;
            try (InputStream in = source.getInputStream()) { nested = in.readNBytes(MAX_BYTES + 1); }
            target.setContent(new String(sanitize(nested), StandardCharsets.US_ASCII), "application/octet-stream");
            target.setDisposition(Part.ATTACHMENT);
            target.setFileName("attached.eml");
        } else {
            target.setText("Sanitized proof content.");
        }
    }
    private static MimeMessage sanitizedMessage() {
        return new MimeMessage(Session.getInstance(new Properties())) {
            @Override protected void updateMessageID() throws MessagingException {
                // Jakarta Mail recursively saves attached messages. Keep their safe IDs.
                if (getHeader("Message-ID") == null)
                    setHeader("Message-ID", "<sanitized@example.invalid>");
            }
        };
    }
    static String aliasId(String value) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return "<" + HexFormat.of().formatHex(hash, 0, 12) + "@example.invalid>";
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
