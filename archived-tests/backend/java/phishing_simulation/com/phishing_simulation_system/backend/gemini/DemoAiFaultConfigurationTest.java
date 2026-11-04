package phishing_simulation.com.phishing_simulation_system.backend.gemini;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import phishing_simulation.com.phishing_simulation_system.ai.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import static org.junit.jupiter.api.Assertions.*;

class DemoAiFaultConfigurationTest {
    @Test void faultIsProfileRestrictedAndOnlyTargetsSelectedResult() {
        for (boolean demo : List.of(false, true)) {
            var calls = new AtomicInteger();
            try (var context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().setActiveProfiles(demo
                        ? new String[]{"mvp", "gemini", "demo-ai-fault"}
                        : new String[]{"mvp", "gemini"});
                context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                        Map.of("MVP_DEMO_AI_FAULT_RESULT_ID", "3")));
                context.registerBean("aiClient", AiClient.class, () -> request -> {
                    calls.incrementAndGet();
                    return null;
                });
                context.registerBean(Clock.class, () -> Clock.fixed(Instant.parse("2026-10-23T08:00:00Z"), ZoneOffset.UTC));
                context.register(DemoAiFaultConfiguration.class);
                context.refresh();
                var client = context.getBean(AiClient.class);
                var request = request(3);
                if (demo) {
                    var attempt = client.generateReply(request);
                    assertEquals(AiAttempt.Disposition.GENERATION_FAILED, attempt.disposition());
                    assertEquals(ProviderFailure.Kind.UNAVAILABLE, attempt.failure());
                    assertTrue(attempt.recoverable());
                    assertNull(attempt.candidate());
                    assertEquals(0, calls.get());
                } else {
                    assertNull(client.generateReply(request));
                    assertEquals(1, calls.get());
                }
                client.generateReply(request(4));
                assertEquals(demo ? 1 : 2, calls.get());
            }
        }
    }

    private AiRequest request(long id) {
        return new AiRequest(new Scope(1, 2, id), "input", "scenario", "persona", "subject", "initial", List.of());
    }
}
