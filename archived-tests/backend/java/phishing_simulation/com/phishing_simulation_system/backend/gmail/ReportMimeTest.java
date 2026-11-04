package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

class ReportMimeTest {
    String raw(String value) { return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8)); }
    String report(String attachment) {
        return "From: participant@example.invalid\r\nContent-Type: multipart/mixed; boundary=x\r\n\r\n--x\r\n"+attachment+"\r\n--x--\r\n";
    }
    @Test void taskOneSanitizedInitialAndReplyReports() throws Exception {
        Path fixtures=Path.of("../docs/fixtures/gmail-live");
        for(String file:new String[]{"initial-report.eml","reply-report.eml"}) {
            var result=ReportMime.parse(Base64.getEncoder().encodeToString(Files.readAllBytes(fixtures.resolve(file))),ReportMime.DEFAULT_LIMITS);
            assertNull(result.reason(),file); assertNotNull(result.messageId()); assertEquals("participant@example.invalid",result.reporter());
        }
    }
    @Test void base64EmlInsideNestedMultipart() {
        String inner="Message-ID: <original@example.invalid>\r\nContent-Type: text/plain\r\n\r\nOriginal";
        String attachment="Content-Type: application/octet-stream; name=original.eml\r\nContent-Transfer-Encoding: base64\r\n\r\n"+raw(inner);
        String nested="Content-Type: multipart/mixed; boundary=nested\r\n\r\n--nested\r\n"+attachment+"\r\n--nested--\r\n";
        var result=ReportMime.parse(raw(report(nested)),ReportMime.DEFAULT_LIMITS);
        assertNull(result.reason()); assertEquals("<original@example.invalid>",result.messageId());
        assertEquals("DEPTH_LIMIT",ReportMime.parse(raw(report(nested)),new ReportMime.Limits(2000,1)).reason());
        assertEquals("SIZE_LIMIT",ReportMime.parse(raw(report(nested)),new ReportMime.Limits(10,10)).reason());
    }
    @Test void base64Rfc822AndAmbiguousAttachments() {
        String attached="Content-Type: message/rfc822\r\nContent-Transfer-Encoding: base64\r\n\r\n"+raw("Message-ID: <original@example.invalid>\r\n\r\nBody");
        assertNull(ReportMime.parse(raw(report(attached)),ReportMime.DEFAULT_LIMITS).reason());
        assertEquals("AMBIGUOUS_ATTACHMENTS",ReportMime.parse(raw(report(attached+"\r\n--x\r\n"+attached)),ReportMime.DEFAULT_LIMITS).reason());
    }
}
