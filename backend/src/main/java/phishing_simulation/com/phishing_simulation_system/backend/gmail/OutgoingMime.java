package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Job;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.MailContext;
import phishing_simulation.com.phishing_simulation_system.service.messaging.GmailSender;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts a small inert HTML subset to plain text; only the backend creates links.
 */
public final class OutgoingMime {
    private static final String MARKER = "{{TRAINING_LINK}}";
    private static final Pattern UNSAFE = Pattern.compile("(?i)([a-z][a-z0-9+.-]*\\s*://|https?:|ftp:|mailto:|javascript:|data:|file:|//|www\\.|[\\p{L}0-9-]+\\.[a-z]{2,}|(?:[0-9]{1,3}\\.){3}[0-9]{1,3}|password|credential|passcode|one[ -]time|verification code|credit card|social security|bank account|private key|api key)");
    private static final Set<String> TAGS = Set.of("p", "br", "div", "span", "b", "strong", "i", "em", "ul", "ol", "li", "a");
    private final String baseUrl;

    public OutgoingMime(String baseUrl) {
        URI uri = URI.create(baseUrl);
        if (!"http".equals(uri.getScheme()) || !Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost())
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/")) || uri.getPort() > 65535)
            throw new IllegalArgumentException("Tracking base URL must be an HTTP localhost origin");
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    private static String initialText(String body) {
        if (!body.contains("<")) return body;
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());
            var root = builder.parse(new InputSource(new StringReader("<root>" + body.replaceAll("(?i)<br\\s*>", "<br/>") + "</root>"))).getDocumentElement();
            StringBuilder text = new StringBuilder();
            for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) append(n, text, 0);
            return text.toString().strip();
        } catch (Exception e) {
            throw new IllegalArgumentException("Initial template must contain inert text/HTML", e);
        }
    }

    private static void append(Node node, StringBuilder text, int depth) {
        if (depth > 32) throw new IllegalArgumentException("Template nesting exceeds limit");
        if (node.getNodeType() == Node.TEXT_NODE) {
            text.append(node.getNodeValue());
            return;
        }
        if (node.getNodeType() != Node.ELEMENT_NODE || !TAGS.contains(node.getNodeName()))
            throw new IllegalArgumentException("Unsupported template markup");
        var attributes = node.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attr = attributes.item(i);
            if (!node.getNodeName().equals("a") || !attr.getNodeName().equals("href") || !attr.getNodeValue().equals(MARKER))
                throw new IllegalArgumentException("Only the training marker may be a link");
        }
        if (node.getNodeName().equals("a") && attributes.getNamedItem("href") != null) text.append(MARKER).append(' ');
        for (Node n = node.getFirstChild(); n != null; n = n.getNextSibling()) append(n, text, depth + 1);
        if (Set.of("p", "div", "br", "li").contains(node.getNodeName())) text.append('\n');
    }

    public static void header(String value) {
        if (value == null || value.isBlank() || value.chars().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029))
            throw new IllegalArgumentException("Headers must be nonblank and single-line");
    }

    public static void address(String value) {
        header(value);
        if (!value.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+"))
            throw new IllegalArgumentException("One bare mailbox address is required");
    }

    public static void messageId(String value) {
        header(value);
        if (!value.matches("<[^<>\\s@]+@[^<>\\s@]+>")) throw new IllegalArgumentException("Invalid RFC Message-ID");
    }

    public Rendered render(Job job, MailContext context, String mailbox) {
        address(mailbox);
        address(job.recipient());
        header(job.subject());
        messageId(job.messageId());
        if (job.body() == null || job.body().length() > 100_000)
            throw new IllegalArgumentException("Template exceeds content limit");
        if (context.mailboxId() != null && !context.mailboxId().equalsIgnoreCase(mailbox))
            throw new IllegalArgumentException("Sending mailbox differs from the original receipt");
        if (!context.trackingToken().matches("[A-Za-z0-9-]{1,100}"))
            throw new IllegalArgumentException("Invalid tracking token");
        if (context.inReplyTo() != null) messageId(context.inReplyTo());
        if (context.references() != null) {
            header(context.references());
            for (String id : context.references().split(" ")) messageId(id);
        }
        if (job.inboundId() != null && (context.threadId() == null || context.inReplyTo() == null))
            throw new IllegalArgumentException("Reply threading is required");
        String text = job.inboundId() == null ? initialText(job.body()) : job.body();
        if (job.inboundId() != null && (text.length() < 1 || text.length() > 1500 || text.contains("<") || text.contains(">")))
            throw new IllegalArgumentException("Reply must be 1-1500 characters of plain text");
        String withoutMarker = text.replace(MARKER, "");
        if (text.isBlank() || text.length() > 100_000 || withoutMarker.contains("{{") || withoutMarker.contains("}}")
                || UNSAFE.matcher(withoutMarker).find() || UNSAFE.matcher(job.subject()).find())
            throw new IllegalArgumentException("Outgoing content violates training boundaries");
        String body = text.replace(MARKER, baseUrl + "/t/" + context.trackingToken());
        try {
            MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()));
            mime.setFrom(new InternetAddress(mailbox));
            mime.setRecipient(Message.RecipientType.TO, new InternetAddress(job.recipient()));
            mime.setSubject(job.subject(), StandardCharsets.UTF_8.name());
            mime.setSentDate(Date.from(job.createdAt()));
            mime.setText(body, StandardCharsets.UTF_8.name());
            if (context.inReplyTo() != null) mime.setHeader("In-Reply-To", context.inReplyTo());
            if (context.references() != null) mime.setHeader("References", context.references());
            mime.saveChanges();
            mime.setHeader("Message-ID", job.messageId());
            var bytes = new ByteArrayOutputStream();
            mime.writeTo(bytes);
            return new Rendered(job.subject(), body, new GmailSender.Request(mailbox, job.recipient(),
                    Base64.getEncoder().encodeToString(bytes.toByteArray()), job.messageId(), context.threadId(), context.inReplyTo(), context.references()));
        } catch (MessagingException | IOException e) {
            throw new IllegalArgumentException("Cannot build outgoing MIME", e);
        }
    }

    public record Rendered(String subject, String body, GmailSender.Request request) {
    }
}
