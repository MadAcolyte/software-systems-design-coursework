package com.dev.backend.gmail;

import com.dev.backend.email.IncomingEmail;
import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportInboxReaderTest {
    private final GmailTokenService tokens = mock(GmailTokenService.class);

    private static String base64Url(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the inbox listing for the list URL and the full message for a message-get URL. */
    private static MockHttpTransport routingTransport(String listJson, String messageJson) {
        return new MockHttpTransport() {
            @Override
            public LowLevelHttpRequest buildRequest(String method, String url) {
                String body = url.contains("/messages/") ? messageJson : listJson;
                return new MockLowLevelHttpRequest() {
                    @Override
                    public LowLevelHttpResponse execute() {
                        return new MockLowLevelHttpResponse().setContentType("application/json").setContent(body);
                    }
                };
            }
        };
    }

    @Test
    void listsInboxAndReturnsFullBodyIncludingForwardedOriginal() {
        String forwarded = "Please check this.\n---------- Forwarded message ----------\n"
                + "Subject: Action required: your password expires\n> Reset your password";
        String messageJson = "{\"id\":\"m1\",\"threadId\":\"t1\",\"payload\":{\"mimeType\":\"text/plain\","
                + "\"headers\":[{\"name\":\"From\",\"value\":\"Reporter <3@example.com>\"},"
                + "{\"name\":\"Message-ID\",\"value\":\"<report-1@mail>\"}],"
                + "\"body\":{\"data\":\"" + base64Url(forwarded) + "\"}}}";
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.REPORTS)).thenReturn("access-secret");
        ReportInboxReader reader = new ReportInboxReader(tokens,
                routingTransport("{\"messages\":[{\"id\":\"m1\"}]}", messageJson));

        List<IncomingEmail> reports = reader.readReports(1L);

        assertEquals(1, reports.size());
        IncomingEmail report = reports.get(0);
        assertEquals("3@example.com", report.fromEmail());
        assertEquals("<report-1@mail>", report.rfcMessageId());
        assertTrue(report.text().contains("Forwarded message"));
        assertTrue(report.text().contains("Subject: Action required: your password expires"));
    }

    @Test
    void returnsEmptyWhenInboxHasNoMessages() {
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.REPORTS)).thenReturn("access-secret");
        ReportInboxReader reader = new ReportInboxReader(tokens, routingTransport("{}", "{}"));

        assertTrue(reader.readReports(1L).isEmpty());
    }
}
