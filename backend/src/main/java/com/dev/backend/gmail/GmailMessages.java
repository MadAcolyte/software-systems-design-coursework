package com.dev.backend.gmail;

import com.google.api.services.gmail.model.Message;
import com.google.api.services.gmail.model.MessagePart;
import com.google.api.services.gmail.model.MessagePartHeader;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Pulls the fields we use out of a Gmail message; shared by the thread reader and the report reader. */
final class GmailMessages {
    private GmailMessages() {
    }

    static String header(Message message, String name) {
        MessagePart payload = message.getPayload();
        if (payload == null || payload.getHeaders() == null) {
            return null;
        }
        return payload.getHeaders().stream()
                .filter(header -> name.equalsIgnoreCase(header.getName()))
                .map(MessagePartHeader::getValue)
                .findFirst()
                .orElse(null);
    }

    static String senderEmail(Message message) {
        String fromHeader = header(message, "From");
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

    /** The plain-text body as received, quoted history included, or the snippet when there is no text part. */
    static String plainText(Message message) {
        String plain = findPlainText(message.getPayload());
        return plain != null && !plain.isBlank() ? plain : message.getSnippet();
    }

    /** Keeps only the new text, dropping the quoted history mail clients append under a reply. */
    static String stripQuotedReply(String body) {
        if (body == null) {
            return null;
        }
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
}
