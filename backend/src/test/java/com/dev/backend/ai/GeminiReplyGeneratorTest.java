package com.dev.backend.ai;

import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiReplyGeneratorTest {
    private static final PersuasionContext CONTEXT = new PersuasionContext(
            "IT Helpdesk",
            "Password expiry notice",
            "Your password expires today. Reset it to keep access.",
            "https://training.example.com/landing?t=abc",
            List.of(new PersuasionTurn(ReplyRole.FROM_TARGET, "Is this really from our IT team?")));

    private GeminiReplyGenerator generatorReturning(MockLowLevelHttpResponse response) {
        GeminiProperties properties = new GeminiProperties();
        properties.setApiKey("gemini-secret");
        properties.setModel("gemini-2.5-flash");
        properties.setBaseUrl("https://generativelanguage.googleapis.com/v1beta/");
        MockHttpTransport transport = new MockHttpTransport.Builder().setLowLevelHttpResponse(response).build();
        return new GeminiReplyGenerator(new GeminiClient(properties, transport));
    }

    private static MockLowLevelHttpResponse jsonResponse(String body) {
        return new MockLowLevelHttpResponse().setContentType("application/json").setContent(body);
    }

    @Test
    void sendsSystemInstructionAndConversationThenReturnsTrimmedReply() throws IOException {
        MockLowLevelHttpResponse response = jsonResponse(
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"  Yes, it's us. Click the link to confirm.  \"}]}}]}");
        MockHttpTransport transport = new MockHttpTransport.Builder().setLowLevelHttpResponse(response).build();
        GeminiProperties properties = new GeminiProperties();
        properties.setApiKey("gemini-secret");
        properties.setModel("gemini-2.5-flash");
        properties.setBaseUrl("https://generativelanguage.googleapis.com/v1beta/");
        GeminiReplyGenerator generator = new GeminiReplyGenerator(new GeminiClient(properties, transport));

        assertEquals("Yes, it's us. Click the link to confirm.", generator.composeReply(CONTEXT));

        MockLowLevelHttpRequest request = transport.getLowLevelHttpRequest();
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
                request.getUrl());
        assertTrue(request.getHeaderValues("x-goog-api-key").contains("gemini-secret"));
        String sentBody = request.getContentAsString();
        assertTrue(sentBody.contains("IT Helpdesk"));
        assertTrue(sentBody.contains("https://training.example.com/landing?t=abc"));
        assertTrue(sentBody.contains("Is this really from our IT team?"));
    }

    @Test
    void failsWhenProviderReturnsError() {
        GeminiReplyGenerator generator = generatorReturning(jsonResponse("{\"error\":{}}").setStatusCode(429));

        AiReplyUnavailableException thrown =
                assertThrows(AiReplyUnavailableException.class, () -> generator.composeReply(CONTEXT));
        assertTrue(thrown.getMessage().contains("429"));
    }

    @Test
    void failsWhenResponseHasNoCandidateText() {
        GeminiReplyGenerator generator = generatorReturning(jsonResponse("{\"candidates\":[]}"));

        assertThrows(AiReplyUnavailableException.class, () -> generator.composeReply(CONTEXT));
    }

    @Test
    void failsWhenApiKeyIsMissing() {
        GeminiProperties properties = new GeminiProperties();
        properties.setApiKey("  ");
        GeminiReplyGenerator generator =
                new GeminiReplyGenerator(new GeminiClient(properties, new MockHttpTransport.Builder().build()));

        assertThrows(AiReplyUnavailableException.class, () -> generator.composeReply(CONTEXT));
    }
}
