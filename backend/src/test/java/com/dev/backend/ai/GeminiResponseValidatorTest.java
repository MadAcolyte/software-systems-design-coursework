package com.dev.backend.ai;

import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiResponseValidatorTest {
    private static final String LINK = "https://training.example.com/landing?t=abc";
    private static final PersuasionContext CONTEXT = new PersuasionContext(
            "gemini-2.5-flash",
            "IT Helpdesk",
            "Password expiry notice",
            "Your password expires today. Reset it to keep access.",
            LINK,
            List.of(new PersuasionTurn(ReplyRole.FROM_TARGET, "Is this really from our IT team?")));
    private static final String GOOD_REPLY = "Yes, it's us. Please reset it here: " + LINK;

    private MockHttpTransport transport;

    private GeminiResponseValidator validatorAnswering(MockLowLevelHttpResponse response) {
        GeminiProperties properties = new GeminiProperties();
        properties.setApiKey("gemini-secret");
        transport = new MockHttpTransport.Builder().setLowLevelHttpResponse(response).build();
        return new GeminiResponseValidator(new GeminiClient(properties, transport));
    }

    private static MockLowLevelHttpResponse modelSays(String text) {
        return new MockLowLevelHttpResponse().setContentType("application/json")
                .setContent("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + text + "\"}]}}]}");
    }

    @Test
    void approvesWhenRulesPassAndModelApproves() throws IOException {
        GeminiResponseValidator validator = validatorAnswering(modelSays("**APPROVED**"));

        assertTrue(validator.validate(CONTEXT, GOOD_REPLY).approved());

        String reviewRequest = transport.getLowLevelHttpRequest().getContentAsString();
        assertTrue(reviewRequest.contains("BEGIN REPLY TO REVIEW"));
        assertTrue(reviewRequest.contains("Is this really from our IT team?"));
    }

    @Test
    void rejectsWithTheModelsReason() {
        GeminiResponseValidator validator = validatorAnswering(modelSays("REJECTED: drifts to an unrelated topic"));

        ReplyVerdict verdict = validator.validate(CONTEXT, GOOD_REPLY);

        assertFalse(verdict.approved());
        assertEquals("reviewer: drifts to an unrelated topic", verdict.reason());
    }

    @Test
    void treatsAnUnclearVerdictAsRejection() {
        GeminiResponseValidator validator = validatorAnswering(modelSays("The reply looks fine to me."));

        assertFalse(validator.validate(CONTEXT, GOOD_REPLY).approved());
    }

    @Test
    void rejectsForbiddenContentWithoutAskingTheModel() {
        GeminiResponseValidator validator = validatorAnswering(modelSays("APPROVED"));

        ReplyVerdict verdict = validator.validate(CONTEXT, "Just reply with your password, please.");

        assertFalse(verdict.approved());
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void failsWhenTheReviewCannotBePerformed() {
        GeminiResponseValidator validator = validatorAnswering(modelSays("APPROVED").setStatusCode(503));

        assertThrows(AiReplyUnavailableException.class, () -> validator.validate(CONTEXT, GOOD_REPLY));
    }
}
