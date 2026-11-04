package phishing_simulation.com.phishing_simulation_system.ai;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

public final class ValidatedAiClient implements AiClient {
    private final AiGenerator generator;
    private final AiReviewer reviewer;
    private final String model;
    private final Clock clock;

    public ValidatedAiClient(AiGenerator generator, AiReviewer reviewer, String model, Clock clock) {
        this.generator = Objects.requireNonNull(generator);
        this.reviewer = Objects.requireNonNull(reviewer);
        this.model = Objects.requireNonNull(model);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public AiAttempt generateReply(AiRequest request) {
        Objects.requireNonNull(request);
        Instant start = clock.instant(), generated = null, reviewStart = null;
        String candidate = null, normalized = null;
        try {
            candidate = generator.generate(request);
            generated = clock.instant();
            var validation = new CandidateValidator().validate(candidate);
            normalized = validation.text();
            if (!validation.valid()) {
                return AiAttempt.deterministicRejected(candidate, validation, model,
                        start, clock.instant(), generated);
            }
            reviewStart = clock.instant();
            var review = reviewer.review(request, normalized);
            if (review == null) throw new ProviderFailure(ProviderFailure.Kind.MALFORMED);

            return AiAttempt.reviewed(candidate, normalized, review, model,
                    start, clock.instant(), generated, reviewStart);
        } catch (ProviderFailure failure) {
            return AiAttempt.failed(candidate, normalized, failure, model,
                    start, clock.instant(), generated, reviewStart);
        } catch (RuntimeException failure) {
            return AiAttempt.failed(candidate, normalized, new ProviderFailure(ProviderFailure.Kind.MALFORMED),
                    model, start, clock.instant(), generated, reviewStart);
        }
    }
}
