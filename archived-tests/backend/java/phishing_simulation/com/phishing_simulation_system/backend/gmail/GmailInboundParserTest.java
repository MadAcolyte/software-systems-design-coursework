package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.io.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GmailInboundParserTest {
    MimeMessage message() throws Exception {
        var message = new MimeMessage(Session.getInstance(new Properties()));
        message.setFrom("employee@example.invalid"); message.setSubject("Employee reply");
        message.setText("hello"); message.saveChanges(); return message;
    }
    GmailTransport.Observed observed(MimeMessage mime, Set<String> labels) throws Exception {
        var out = new ByteArrayOutputStream(); mime.writeTo(out);
        return new GmailTransport.Observed("gmail","thread",labels,out.toByteArray());
    }
    @Test void rawMimeRetainsEmbeddedEmailAndAllHeadersWithoutUsingAttachmentAsReplyText() throws Exception {
        var outer = message(); var original = message(); original.setText("original simulation");
        var multipart = new MimeMultipart();
        var text = new MimeBodyPart(); text.setText("I am reporting this"); multipart.addBodyPart(text);
        var attachment = new MimeBodyPart(); attachment.setContent(original,"message/rfc822");
        attachment.setFileName("original.eml"); attachment.setDisposition(Part.ATTACHMENT); multipart.addBodyPart(attachment);
        outer.setContent(multipart); outer.setHeader("In-Reply-To","<parent@example.invalid>");
        outer.setHeader("References","<initial@example.invalid> <parent@example.invalid>"); outer.saveChanges();
        var observed = observed(outer,Set.of("INBOX"));
        var input = GmailInboundParser.parse("sender@example.invalid",observed,Instant.EPOCH);
        assertArrayEquals(observed.raw(),Base64.getDecoder().decode(input.rawMimeBase64()));
        assertEquals("I am reporting this",input.content()); assertEquals("REVIEW",input.disposition());
        assertEquals("<parent@example.invalid>",input.inReplyTo()); assertEquals("INBOX",input.labels());
        var saved = new MimeMessage(Session.getInstance(new Properties()),new ByteArrayInputStream(Base64.getDecoder().decode(input.rawMimeBase64())));
        var embedded = (MimeMessage)((Multipart)saved.getContent()).getBodyPart(1).getContent();
        assertEquals(original.getMessageID(),embedded.getMessageID()); assertEquals("original simulation",embedded.getContent());
    }
    @Test void autoSubmittedNoIsHumanAndAutomaticFixturesAreIgnored() throws Exception {
        var message = message(); message.setHeader("Auto-Submitted","no");
        assertEquals("REVIEW",GmailInboundParser.parse("sender",observed(message,Set.of()),Instant.EPOCH).disposition());
        for (var fixture : Map.of("Auto-Submitted","auto-replied","Precedence","bulk",
                "X-Autoreply","yes","X-Autorespond","yes","X-Auto-Response-Suppress","All","Return-Path","<>").entrySet()) {
            var auto = message(); auto.setHeader(fixture.getKey(),fixture.getValue());
            var input = GmailInboundParser.parse("sender",observed(auto,Set.of()),Instant.EPOCH);
            assertEquals("IGNORED",input.disposition(),fixture.getKey()); assertEquals("AUTOMATIC_REPLY",input.quarantineReason());
        }
    }
    @Test void outgoingLabelsSharedAccountSendersAndMalformedMessagesNeverBecomeHumanInput() throws Exception {
        for (String label : List.of("SENT","DRAFT"))
            assertEquals("IGNORED",GmailInboundParser.parse("sender",observed(message(),Set.of(label)),Instant.EPOCH).disposition());
        var sent = message(); sent.setFrom("Sender <sender@example.invalid>");
        assertEquals("IGNORED",GmailInboundParser.parse(Set.of("sender@example.invalid","reports@example.invalid"),
                observed(sent,Set.of("INBOX")),Instant.EPOCH).disposition());
        var malformed = new GmailTransport.Observed("bad","thread",Set.of(),"broken MIME".getBytes());
        var saved = GmailInboundParser.parse("sender",malformed,Instant.EPOCH);
        assertEquals("MALFORMED_MIME",saved.quarantineReason()); assertNotNull(saved.rawMimeBase64());
        var duplicate = message(); duplicate.addHeader("Message-ID","<duplicate@example.invalid>");
        assertEquals("MALFORMED_MIME",GmailInboundParser.parse("sender",observed(duplicate,Set.of()),Instant.EPOCH).quarantineReason());
    }
}
