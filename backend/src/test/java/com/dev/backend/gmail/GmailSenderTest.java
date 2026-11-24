package com.dev.backend.gmail;

import com.dev.backend.email.DeliveryOutcomeUnknownException;
import com.dev.backend.email.MessageNotSentException;
import com.dev.backend.email.OutgoingEmail;
import com.dev.backend.email.SentMessage;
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
    private static final OutgoingEmail VALID_EMAIL =
            new OutgoingEmail("sender@example.com", "recipient@example.com", "Subject", "Body");
    private final GmailTokenService tokens = mock(GmailTokenService.class);
    private final MockLowLevelHttpResponse response = new MockLowLevelHttpResponse()
            .setContentType("application/json").setContent("{\"id\":\"gmail-message-id\"}");
    private final MockHttpTransport transport = new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(response).build();
    private GmailSender sender;

    @BeforeEach
    void setUp() {
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.SENDER)).thenReturn("access-secret");
        sender = new GmailSender(tokens, transport);
    }

    @Test
    void sendsUtf8HtmlToOneRecipientAndReturnsGmailId() throws Exception {
        String subject = "Za\u017c\u00f3\u0142\u0107 g\u0119\u015bl\u0105 ja\u017a\u0144";
        String html = "<p>Wiadomo\u015b\u0107 \u2713</p>\r\nBcc: body@example.com\n".repeat(100);

        assertEquals("gmail-message-id", sender.send(1L,
                new OutgoingEmail("sender@example.com", "recipient@example.com", subject, html)).messageId());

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
        verify(tokens).getAccessToken(1L, GmailConnectionPurpose.SENDER);
        verifyNoMoreInteractions(tokens);
    }

    @Test
    void placesReplyInThreadWithReferenceHeadersAndReturnsThreadId() throws Exception {
        MockHttpTransport replyTransport = new MockHttpTransport.Builder()
                .setLowLevelHttpResponse(new MockLowLevelHttpResponse().setContentType("application/json")
                        .setContent("{\"id\":\"reply-id\",\"threadId\":\"thread-123\"}"))
                .build();
        GmailSender replySender = new GmailSender(tokens, replyTransport);

        SentMessage sent = replySender.send(1L,
                new OutgoingEmail("sender@example.com", "recipient@example.com", "Subject", "Body",
                        "thread-123", "<msg-42@mail.gmail.com>"));

        assertEquals("reply-id", sent.messageId());
        assertEquals("thread-123", sent.threadId());
        Message payload = GsonFactory.getDefaultInstance()
                .fromString(replyTransport.getLowLevelHttpRequest().getContentAsString(), Message.class);
        assertEquals("thread-123", payload.getThreadId());
        MimeMessage mime = new MimeMessage(Session.getInstance(new Properties()),
                new ByteArrayInputStream(Base64.getUrlDecoder().decode(payload.getRaw())));
        assertEquals("<msg-42@mail.gmail.com>", mime.getHeader("In-Reply-To", null));
        assertEquals("<msg-42@mail.gmail.com>", mime.getHeader("References", null));
    }

    @Test
    void rejectsMissingOrganizationBeforeObtainingTokenOrSending() {
        assertThrows(IllegalArgumentException.class,
                () -> sender.send(null, VALID_EMAIL));
        verifyNoInteractions(tokens);
        assertNull(transport.getLowLevelHttpRequest());
    }

    @ParameterizedTest
    @MethodSource("invalidMessages")
    void rejectsInvalidInputBeforeObtainingTokenOrSending(String from, String to, String subject, String html) {
        assertThrows(MessageNotSentException.class,
                () -> sender.send(1L, new OutgoingEmail(from, to, subject, html)));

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
    void tokenFailureMeansMessageWasNotSent() {
        when(tokens.getAccessToken(1L, GmailConnectionPurpose.SENDER)).thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "No connection"));

        MessageNotSentException error = assertThrows(MessageNotSentException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertEquals("Gmail access could not be obtained for this organization: No connection", error.getMessage());
        assertNull(error.getCause());
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void hidesGoogleErrorDetails() {
        response.setStatusCode(403).setContent("{\"error\":{\"code\":403,\"message\":\"access-secret private-body\"}}");

        DeliveryOutcomeUnknownException error = assertThrows(DeliveryOutcomeUnknownException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertEquals("Gmail sending failed (HTTP 403); delivery status may be unknown", error.getMessage());
        assertNull(error.getCause());
    }

    @Test
    void keepsOnlyGoogleErrorReasonFromRejection() {
        response.setStatusCode(400).setContent("{\"error\":{\"code\":400,\"message\":\"access-secret private-body\","
                + "\"errors\":[{\"reason\":\"invalidArgument\",\"message\":\"private-body\"}]}}");

        DeliveryOutcomeUnknownException error = assertThrows(DeliveryOutcomeUnknownException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertEquals("Gmail sending failed (HTTP 400) (invalidArgument); delivery status may be unknown",
                error.getMessage());
    }

    @Test
    void ignoresGoogleErrorReasonThatIsNotAPlainIdentifier() {
        response.setStatusCode(400).setContent(
                "{\"error\":{\"code\":400,\"errors\":[{\"reason\":\"access-secret private body\"}]}}");

        DeliveryOutcomeUnknownException error = assertThrows(DeliveryOutcomeUnknownException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertFalse(error.getMessage().contains("secret"));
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

        DeliveryOutcomeUnknownException error = assertThrows(DeliveryOutcomeUnknownException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertNull(error.getCause());
        assertEquals(1, attempts.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"id\":\"\"}", "{\"id\":\"   \"}", "not-json"})
    void rejectsMissingConfirmationOrMalformedResponse(String body) {
        response.setContent(body);

        DeliveryOutcomeUnknownException error = assertThrows(DeliveryOutcomeUnknownException.class,
                () -> sender.send(1L, VALID_EMAIL));

        assertNull(error.getCause());
    }
}
