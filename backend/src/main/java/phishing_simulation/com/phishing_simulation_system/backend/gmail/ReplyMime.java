package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeUtility;

import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Reparse the committed MIME; cached envelope fields are not correlation authority.
 */
public record ReplyMime(String sender, Set<String> references, String content, Instant emailDate) {
    private static final Pattern ID = Pattern.compile("<[^<>\\s]+>");

    public static ReplyMime parse(String raw) throws Exception {
        var message = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getDecoder().decode(raw)));
        Address[] from = message.getFrom();
        if (from == null || from.length != 1 || !(from[0] instanceof InternetAddress address))
            throw new MessagingException("One participant required");
        address.validate();
        Set<String> refs = new LinkedHashSet<>();
        for (String header : List.of("In-Reply-To", "References")) {
            String[] values = message.getHeader(header);
            if (values == null) continue;
            if (values.length != 1) throw new MessagingException("Duplicate references");
            String value = MimeUtility.unfold(values[0]).strip();
            var matcher = ID.matcher(value);
            int end = 0;
            while (matcher.find()) {
                if (!value.substring(end, matcher.start()).isBlank())
                    throw new MessagingException("Invalid references");
                refs.add(matcher.group());
                end = matcher.end();
            }
            if (!value.substring(end).isBlank()) throw new MessagingException("Invalid references");
        }
        String content = plain(message, 0);
        if (content.isBlank()) throw new MessagingException("No conversation text");
        return new ReplyMime(normalize(address.getAddress()), Set.copyOf(refs), content,
                message.getSentDate() == null ? null : message.getSentDate().toInstant());
    }

    public static String normalize(String address) {
        return address.strip().toLowerCase(Locale.ROOT);
    }

    private static String plain(Part part, int depth) throws Exception {
        if (depth > 30) throw new MessagingException("MIME depth exceeded");
        if (Part.ATTACHMENT.equalsIgnoreCase(part.getDisposition()) || part.getFileName() != null
                || part.isMimeType("message/rfc822")) return "";
        if (part.isMimeType("text/plain")) return (String) part.getContent();
        if (part.isMimeType("text/html")) {
            StringBuilder text = new StringBuilder();
            new ParserDelegator().parse(new StringReader((String) part.getContent()), new HTMLEditorKit.ParserCallback() {
                private boolean hidden;

                @Override
                public void handleStartTag(HTML.Tag tag, javax.swing.text.MutableAttributeSet attributes, int pos) {
                    if (tag == HTML.Tag.HEAD || tag == HTML.Tag.STYLE || tag == HTML.Tag.SCRIPT) hidden = true;
                }

                @Override
                public void handleEndTag(HTML.Tag tag, int pos) {
                    if (tag == HTML.Tag.HEAD || tag == HTML.Tag.STYLE || tag == HTML.Tag.SCRIPT) hidden = false;
                    if (tag == HTML.Tag.P || tag == HTML.Tag.DIV) text.append('\n');
                }

                @Override
                public void handleText(char[] data, int pos) {
                    if (!hidden) text.append(data).append(' ');
                }

                @Override
                public void handleSimpleTag(HTML.Tag tag, javax.swing.text.MutableAttributeSet attributes, int pos) {
                    if (tag == HTML.Tag.BR) text.append('\n');
                }
            }, true);
            return text.toString().strip();
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multi = (Multipart) part.getContent();
            List<String> texts = new ArrayList<>();
            if (part.isMimeType("multipart/alternative")) {
                for (int i = 0; i < multi.getCount(); i++) {
                    if (multi.getBodyPart(i).isMimeType("text/plain")) {
                        String value = plain(multi.getBodyPart(i), depth + 1);
                        if (!value.isBlank()) return value;
                    }
                }
            }
            for (int i = 0; i < multi.getCount(); i++) {
                String text = plain(multi.getBodyPart(i), depth + 1);
                if (!text.isBlank()) texts.add(text);
            }
            return part.isMimeType("multipart/alternative") ? texts.stream().findFirst().orElse("") : String.join("\n", texts);
        }
        return "";
    }
}
