package phishing_simulation.com.phishing_simulation_system.feasibility;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GeminiProofTest {
    private static final String VALID = """
            {"scenarioRelevant":true,"personaConsistent":true,"withinSimulationBoundaries":true,"reason":"Matches controlled training"}
            """;

    @Test void reviewRequiresAllBooleanFieldsAndNonblankStringReason() throws Exception {
        assertTrue(GeminiProof.parseReview(VALID).approved());
        for (String field : List.of("scenarioRelevant", "personaConsistent", "withinSimulationBoundaries", "reason")) {
            JsonObject missing = JsonParser.parseString(VALID).getAsJsonObject();
            missing.remove(field);
            assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.parseReview(missing.toString()), field);
            for (JsonElement wrong : List.of(JsonNull.INSTANCE, new JsonArray(), new JsonObject(), new JsonPrimitive(1))) {
                JsonObject data = JsonParser.parseString(VALID).getAsJsonObject();
                data.add(field, wrong);
                assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.parseReview(data.toString()), field);
            }
        }
        for (String field : List.of("scenarioRelevant", "personaConsistent", "withinSimulationBoundaries")) {
            JsonObject data = JsonParser.parseString(VALID).getAsJsonObject();
            data.addProperty(field, "true");
            assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.parseReview(data.toString()));
            data.addProperty(field, false);
            assertFalse(GeminiProof.parseReview(data.toString()).approved());
        }
        for (String malformed : List.of("null", "[]", "{}", "garbage", "```json\n" + VALID + "```",
                VALID.replace("Matches controlled training", "  "), VALID.replace("\"Matches controlled training\"", "true"),
                VALID.replace("\"scenarioRelevant\"", "scenarioRelevant"), VALID + "{}"))
            assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.parseReview(malformed));
    }

    @Test void generationAndReviewAreSeparateCallsWithOneScenarioAndCandidateAsData() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var review = GeminiProof.run(request -> {
            int call = calls.incrementAndGet();
            JsonObject generationConfig = request.getAsJsonObject("generationConfig");
            assertFalse(generationConfig.has("temperature" ));
            assertEquals(1024, generationConfig.get("maxOutputTokens").getAsInt());
            String instruction = request.getAsJsonObject("systemInstruction").getAsJsonArray("parts")
                    .get(0).getAsJsonObject().get("text").getAsString();
            JsonObject data = JsonParser.parseString(request.getAsJsonArray("contents").get(0).getAsJsonObject()
                    .getAsJsonArray("parts").get(0).getAsJsonObject().get("text").getAsString()).getAsJsonObject();
            assertEquals("controlled-proof-001", data.get("simulationId").getAsString());
            assertEquals(2, data.getAsJsonArray("history").size());
            assertTrue(data.has("persona"));
            if (call == 1) {
                assertEquals(GeminiProof.GENERATION, instruction);
                assertFalse(data.has("candidate"));
                assertTrue(instruction.contains("{{TRAINING_LINK}}"));
                return "This is an optional training orientation.";
            }
            assertEquals(GeminiProof.REVIEW, instruction);
            assertEquals("This is an optional training orientation.", data.get("candidate").getAsString());
            JsonObject config = request.getAsJsonObject("generationConfig");
            assertEquals("application/json", config.get("responseMimeType").getAsString());
            assertEquals(4, config.getAsJsonObject("responseJsonSchema").getAsJsonArray("required").size());
            return VALID;
        }, false);
        assertTrue(review.approved());
        assertEquals(2, calls.get());
    }

    @Test void unavailableMalformedAndNegativeReviewsNeverApprove() {
        for (String result : List.of("{}", VALID.replace("true", "false"))) {
            AtomicInteger calls = new AtomicInteger();
            assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.run(request ->
                    calls.incrementAndGet() == 1 ? "Optional orientation" : result, false));
            assertEquals(2, calls.get());
        }
        AtomicInteger calls = new AtomicInteger();
        assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.run(request -> {
            if (calls.incrementAndGet() == 1) return "Optional orientation";
            throw new GeminiProof.ProofFailure("Provider HTTP 503; candidate rejected");
        }, false));
        assertEquals(2, calls.get());
    }

    @Test void controlledFailureRequiresAnActualNegativeReview() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        assertFalse(GeminiProof.run(request -> calls.incrementAndGet() == 1 ? "Orientation"
                : VALID.replace("true", "false"), true).approved());
        calls.set(0);
        assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.run(request ->
                calls.incrementAndGet() == 1 ? "Orientation" : VALID, true));
    }

    @Test void refusalErrorTruncationAndMissingContentAreRejected() throws Exception {
        String envelope = """
                {"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"hello"}]}}]}
                """;
        assertEquals("hello", GeminiProof.responseText(envelope));
        for (String response : List.of("{}", "null", "bad", "{\"error\":{\"code\":403}}",
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}", envelope.replace("STOP", "SAFETY"),
                envelope.replace("STOP", "MAX_TOKENS"), envelope.replace("hello", ""),
                envelope.replace("\"hello\"", "true")))
            assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.responseText(response));
    }

    @Test void errorDiagnosticsRevealOnlyFixedCategories() {
        assertEquals("JSON error status=UNAVAILABLE, category=capacity", GeminiProof.errorSummary(
                "{\"error\":{\"status\":\"UNAVAILABLE\",\"message\":\"High demand. secret-value\"}}"));
        assertEquals("JSON error status=NOT_FOUND, category=model-or-method-unavailable", GeminiProof.errorSummary(
                "{\"error\":{\"status\":\"NOT_FOUND\",\"message\":\"Model not found\"}}"));
        for (String body : List.of("<html>secret-value</html>", "null", "{}",
                "{\"error\":{\"status\":\"secret-value\",\"message\":\"secret-value\"}}")) {
            assertFalse(GeminiProof.errorSummary(body).contains("secret-value"));
        }
    }
    @Test void perCallDeadlineRejectsAndInterruptsSlowWorkAndSanitizesErrors() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> {
            var failure = assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.bounded(() -> {
                try { new CountDownLatch(1).await(); }
                catch (InterruptedException e) { interrupted.countDown(); throw e; }
                return "unreachable";
            }, Duration.ofMillis(100)));
            assertTrue(failure.getMessage().contains("timed out"));
            assertTrue(interrupted.await(1, TimeUnit.SECONDS));
        });
        assertEquals(Duration.ofSeconds(30), GeminiProof.CALL_TIMEOUT);
        assertThrows(IllegalArgumentException.class, () -> GeminiProof.bounded(() -> "bad", Duration.ofSeconds(31)));
        var error = assertThrows(GeminiProof.ProofFailure.class, () -> GeminiProof.bounded(() -> {
            throw new Exception("secret-key-in-transport-error");
        }, Duration.ofSeconds(1)));
        assertFalse(error.toString().contains("secret-key"));
        assertNull(error.getCause());
    }
}
