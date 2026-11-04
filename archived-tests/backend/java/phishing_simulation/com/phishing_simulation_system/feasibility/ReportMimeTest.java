package phishing_simulation.com.phishing_simulation_system.feasibility;

import org.junit.jupiter.api.Test;
import jakarta.mail.MessagingException;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class ReportMimeTest {
    private byte[] fixture(String name) throws Exception {
        try (var in = getClass().getResourceAsStream("/gmail-proof/" + name)) {
            assertNotNull(in);
            return in.readAllBytes();
        }
    }
    @Test void initialReportRequiresOuterReporterAndEmbeddedId() throws Exception {
        var report = ReportMime.extract(fixture("initial-report.eml"));
        assertEquals(java.util.List.of("<initial@example.invalid>"), report.embeddedIds());
        assertTrue(report.correlates("PARTICIPANT@example.invalid", "<initial@example.invalid>"));
        assertFalse(report.correlates("other@example.invalid", "<initial@example.invalid>"));
        assertFalse(report.correlates("participant@example.invalid", "<reply@example.invalid>"));
    }
    @Test void nestedOctetStreamReplyReportDecodesBase64() throws Exception {
        var report = ReportMime.extract(fixture("reply-report.eml"));
        assertTrue(report.correlates("participant@example.invalid", "<reply@example.invalid>"));
        assertFalse(report.correlates("participant@example.invalid", "<initial@example.invalid>"));
    }
    @Test void rejectsMissingOrMalformedEmbeddedIdAndSubjectOnlyReport() throws Exception {
        String raw = new String(fixture("initial-report.eml"), StandardCharsets.US_ASCII);
        for (String replacement : java.util.List.of("", "Message-ID: broken")) {
            String bad = raw.replace("Message-ID: <initial@example.invalid>", replacement);
            assertThrows(MessagingException.class, () -> ReportMime.extract(bad.getBytes(StandardCharsets.US_ASCII)));
        }
        String text = "From: participant@example.invalid\r\nSubject: Controlled proof\r\n"
                + "Message-ID: <outer@example.invalid>\r\n\r\nMessage-ID: <initial@example.invalid>";
        assertThrows(MessagingException.class, () -> ReportMime.extract(text.getBytes(StandardCharsets.US_ASCII)));
    }
    @Test void rejectsMultipleReportersAndExcessiveNesting() throws Exception {
        String raw = new String(fixture("initial-report.eml"), StandardCharsets.US_ASCII);
        String ambiguous = raw.replace("From: participant@example.invalid", "From: a@example.invalid, b@example.invalid");
        assertThrows(MessagingException.class, () -> ReportMime.extract(ambiguous.getBytes(StandardCharsets.US_ASCII)));
        String nested = "Content-Type: text/plain\r\n\r\nNothing";
        for (int i = 0; i < 15; i++) nested = "Content-Type: multipart/mixed; boundary=b" + i
                + "\r\n\r\n--b" + i + "\r\n" + nested + "\r\n--b" + i + "--\r\n";
        byte[] tooDeep = ("From: participant@example.invalid\r\n" + nested).getBytes(StandardCharsets.US_ASCII);
        assertThrows(MessagingException.class, () -> ReportMime.extract(tooDeep));
        assertThrows(MessagingException.class, () -> ReportMime.extract(new byte[2 * 1024 * 1024 + 1]));
    }
    @Test void sanitizationRetainsCorrelationAndRemovesSensitiveHeadersAndBody() throws Exception {
        for (String name : java.util.List.of("initial-report.eml", "reply-report.eml")) {
            String raw = new String(fixture(name), StandardCharsets.US_ASCII)
                    .replace("Subject: Report", "X-Private: confidential\r\nSubject: Report")
                    .replace("Exercise content", "private body");
            byte[] sanitized = ReportMime.sanitize(raw.getBytes(StandardCharsets.US_ASCII));
            var original = ReportMime.extract(raw.getBytes(StandardCharsets.US_ASCII));
            var report = ReportMime.extract(sanitized);
            assertEquals(original.embeddedIds().stream().map(ReportMime::aliasId).toList(), report.embeddedIds());
            String text = new String(sanitized, StandardCharsets.US_ASCII);
            assertFalse(text.contains("confidential"));
            assertFalse(text.contains("private body"));
        }
    }
    @Test void threadingUsesHeadersNotSubjectText() throws Exception {
        var message = ReportMime.parse(("From: participant@example.invalid\r\n"
                + "References: <initial@example.invalid>\r\n\t<other@example.invalid>\r\n"
                + "In-Reply-To: <reply@example.invalid>\r\n\r\nBody").getBytes(StandardCharsets.US_ASCII));
        assertEquals(java.util.Set.of("<initial@example.invalid>", "<other@example.invalid>", "<reply@example.invalid>"),
                GmailProof.references(message));
    }
}
