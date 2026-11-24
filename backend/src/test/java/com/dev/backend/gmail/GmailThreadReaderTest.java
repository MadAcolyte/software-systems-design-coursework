package com.dev.backend.gmail;

import com.dev.backend.email.IncomingEmail;
import com.dev.backend.email.InboxReadException;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GmailThreadReaderTest {
    private final GmailTokenService tokens = mock(GmailTokenService.class);

    private static String base64Url(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsThreadAndExtractsSenderMessageIdAndPlainTextWithoutQuotedHistory() {
        String body = base64Url("Is this really from IT?\nOn Mon, IT wrote:\n> Reset your password");
        MockLowLevelHttpResponse response = new MockLowLevelHttpResponse().setContentType("application/json")
                .setContent("{\"id\":\"thread-1\",\"messages\":[{\"id\":\"m1\",\"threadId\":\"thread-1\","
                        + "\"snippet\":\"Is this really from IT?\",\"payload\":{\"mimeType\":\"text/plain\","
                        + "\"headers\":[{\"name\":\"From\",\"value\":\"Target <target@example.com>\"},"
                        + "{\"name\":\"Message-ID\",\"value\":\"<rfc-1@mail.gmail.com>\"}],"
                        + "\"body\":{\"data\":\"" + body + "\"}}}]}");
        MockHttpTransport transport = new MockHttpTransport.Builder().setLowLevelHttpResponse(response).build();
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.SENDER)).thenReturn("access-secret");
        GmailThreadReader reader = new GmailThreadReader(tokens, transport);

        List<IncomingEmail> messages = reader.readThread(1L, "thread-1");

        assertEquals(1, messages.size());
        IncomingEmail message = messages.get(0);
        assertEquals("thread-1", message.threadId());
        assertEquals("<rfc-1@mail.gmail.com>", message.rfcMessageId());
        assertEquals("target@example.com", message.fromEmail());
        assertEquals("Is this really from IT?", message.text());

        MockLowLevelHttpRequest request = transport.getLowLevelHttpRequest();
        assertTrue(request.getUrl().startsWith("https://gmail.googleapis.com/gmail/v1/users/me/threads/thread-1"));
        assertEquals("Bearer access-secret", request.getFirstHeaderValue("Authorization"));
    }

    @Test
    void failsWhenGmailReturnsError() {
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.SENDER)).thenReturn("access-secret");
        MockHttpTransport transport = new MockHttpTransport.Builder()
                .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContentType("application/json")
                        .setStatusCode(403).setContent("{\"error\":{}}"))
                .build();
        GmailThreadReader reader = new GmailThreadReader(tokens, transport);

        assertThrows(InboxReadException.class, () -> reader.readThread(1L, "thread-1"));
    }

    @Test
    void rejectsMissingArgumentsBeforeTouchingGmail() {
        GmailThreadReader reader = new GmailThreadReader(tokens, new MockHttpTransport.Builder().build());

        assertThrows(IllegalArgumentException.class, () -> reader.readThread(null, "thread-1"));
        assertThrows(IllegalArgumentException.class, () -> reader.readThread(1L, "  "));
        verifyNoInteractions(tokens);
    }
}
