package com.dev.backend.gmail;

import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.gmail.model.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GmailSenderTest {
    private final GmailTokenService tokens = mock(GmailTokenService.class);
    private final MockLowLevelHttpResponse response = new MockLowLevelHttpResponse()
            .setContentType("application/json").setContent("{\"id\":\"gmail-message-id\"}");
    private final MockHttpTransport transport = new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(response).build();
    private GmailSender sender;

    @BeforeEach
    void setUp() {
        when(tokens.getAccessToken(1L)).thenReturn("access-secret");
        sender = new GmailSender(tokens, transport);
    }

    @Test
    void sendsUtf8HtmlToOneRecipientAndReturnsGmailId() throws Exception {
        String subject = "Za\u017c\u00f3\u0142\u0107 g\u0119\u015bl\u0105 ja\u017a\u0144";
        String html = "<p>Wiadomo\u015b\u0107 \u2713</p>\r\nBcc: body@example.com\n".repeat(100);

        assertEquals("gmail-message-id", sender.send(1L, "sender@example.com", "recipient@example.com", subject, html));

        MockLowLevelHttpRequest request = transport.getLowLevelHttpRequest();
        assertEquals("https://gmail.googleapis.com/gmail/v1/users/me/messages/send", request.getUrl());
        assertEquals("Bearer access-secret", request.getFirstHeaderValue("Authorization"));
        Message payload = GsonFactory.getDefaultInstance().fromString(request.getContentAsString(), Message.class);
        MimeMessage email = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(payload.getRaw())));
        assertEquals("sender@example.com", ((InternetAddress) email.getFrom()[0]).getAddress());
        assertEquals(1, email.getAllRecipients().length);
        assertEquals("recipient@example.com", ((InternetAddress) email.getAllRecipients()[0]).getAddress());
        assertNull(email.getRecipients(jakarta.mail.Message.RecipientType.BCC));
        assertEquals(subject, email.getSubject());
        assertTrue(email.isMimeType("text/html"));
        assertTrue(email.getContentType().toUpperCase().contains("UTF-8"));
        assertEquals(html.replace("\r\n", "\n"), ((String) email.getContent()).replace("\r\n", "\n"));
        verify(tokens).getAccessToken(1L);
        verifyNoMoreInteractions(tokens);
    }

    @Test
    void rejectsMissingOrganizationBeforeObtainingTokenOrSending() {
        assertThrows(IllegalArgumentException.class,
                () -> sender.send(null, "sender@example.com", "recipient@example.com", "Subject", "Body"));
        verifyNoInteractions(tokens);
        assertNull(transport.getLowLevelHttpRequest());
    }

    @ParameterizedTest
    @MethodSource("invalidMessages")
    void rejectsInvalidInputBeforeObtainingTokenOrSending(String from, String to, String subject, String html) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> sender.send(1L, from, to, subject, html));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verifyNoInteractions(tokens);
        assertNull(transport.getLowLevelHttpRequest());
    }

    static Stream<Arguments> invalidMessages() {
        return Stream.of(
                Arguments.of(null, "to@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", null, "Subject", "Body"),
                Arguments.of("from@example.com", "to@example.com", null, "Body"),
                Arguments.of("from@example.com", "to@example.com", "Subject", null),
                Arguments.of("", "to@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", "", "Subject", "Body"),
                Arguments.of("invalid", "to@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", "invalid", "Subject", "Body"),
                Arguments.of("from@example.com", "a@example.com,b@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", "Group: a@example.com;", "Subject", "Body"),
                Arguments.of("Group: a@example.com;", "to@example.com", "Subject", "Body"),
                Arguments.of("from@example.com\r\nBcc: other@example.com", "to@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", "to@example.com\nBcc: other@example.com", "Subject", "Body"),
                Arguments.of("from@example.com", "to@example.com", "Subject\r\nBcc: other@example.com", "Body"));
    }

    @Test
    void preservesTokenServiceFailureWithoutSending() {
        ResponseStatusException missingConnection = new ResponseStatusException(HttpStatus.CONFLICT, "No connection");
        when(tokens.getAccessToken(1L)).thenThrow(missingConnection);

        assertSame(missingConnection, assertThrows(ResponseStatusException.class,
                () -> sender.send(1L, "sender@example.com", "recipient@example.com", "Subject", "Body")));
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void hidesGoogleErrorDetails() {
        response.setStatusCode(403).setContent("{\"error\":{\"code\":403,\"message\":\"access-secret private-body\"}}");

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> sender.send(1L, "sender@example.com", "recipient@example.com", "Subject", "Body"));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertEquals("Gmail sending failed; delivery status may be unknown", error.getReason());
        assertNull(error.getCause());
    }

    @Test
    void doesNotRetryWhenDeliveryStatusIsUnknown() {
        AtomicInteger attempts = new AtomicInteger();
        MockLowLevelHttpRequest failingRequest = new MockLowLevelHttpRequest() {
            @Override
            public MockLowLevelHttpResponse execute() throws IOException {
                attempts.incrementAndGet();
                throw new IOException("access-secret private-body");
            }
        };
        sender = new GmailSender(tokens, new MockHttpTransport.Builder().setLowLevelHttpRequest(failingRequest).build());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> sender.send(1L, "sender@example.com", "recipient@example.com", "Subject", "Body"));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertNull(error.getCause());
        assertEquals(1, attempts.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"id\":\"\"}", "{\"id\":\"   \"}", "not-json"})
    void rejectsMissingConfirmationOrMalformedResponse(String body) {
        response.setContent(body);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> sender.send(1L, "sender@example.com", "recipient@example.com", "Subject", "Body"));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertNull(error.getCause());
    }
}
