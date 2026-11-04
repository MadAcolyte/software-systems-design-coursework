package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

class ReplyMimeTest {
    String mime(String extra, String contentType, String body) {
        return Base64.getEncoder().encodeToString(("From: Employee <EMPLOYEE@example.invalid>\r\n"
                + "In-Reply-To: <initial@example.invalid>\r\n"+extra+"MIME-Version: 1.0\r\nContent-Type: "+contentType+"\r\n\r\n"+body).getBytes(StandardCharsets.UTF_8));
    }
    @Test void htmlOnlyIsPlainDataAndAlternativePrefersPlain() throws Exception {
        var parsed = ReplyMime.parse(mime("", "text/html; charset=UTF-8", "<html><head><style>.secret{}</style></head><body><p>Hello &amp; goodbye</p><script>alert('secret')</script></body></html>"));
        assertEquals("employee@example.invalid",parsed.sender());
        assertTrue(parsed.content().contains("Hello & goodbye"));
        assertFalse(parsed.content().contains("secret")); assertFalse(parsed.content().contains("<"));
        var alternative = ReplyMime.parse(mime("", "multipart/alternative; boundary=part",
                "--part\r\nContent-Type: text/html\r\n\r\n<b>HTML duplicate</b>\r\n--part\r\nContent-Type: text/plain\r\n\r\nplain input\r\n--part--\r\n"));
        assertEquals("plain input",alternative.content());
    }
    @Test void duplicateAndMalformedReferenceHeadersFailClosed() {
        assertThrows(Exception.class,() -> ReplyMime.parse(mime("References: <good> garbage\r\n","text/plain","text")));
        assertThrows(Exception.class,() -> ReplyMime.parse(mime("In-Reply-To: <second>\r\n","text/plain","text")));
    }
}
