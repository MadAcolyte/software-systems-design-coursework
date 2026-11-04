package phishing_simulation.com.phishing_simulation_system.ai;

import java.time.Instant;

/**
 * Persistence handoff for task16. Raw candidate is restricted evidence, never a sent message.
 */
public record AiAttempt(String candidate, String normalizedCandidate, Disposition disposition,
                        String safeReason, String model, Instant startedAt, Instant finishedAt,
                        Instant generationFinishedAt, Instant reviewStartedAt,
                        ProviderFailure.Kind failure, boolean recoverable, AiReviewer.Review review) {
    public static AiAttempt deterministicRejected(String candidate, CandidateValidator.Result validation,
                                                  String model, Instant startedAt, Instant finishedAt,
                                                  Instant generationFinishedAt) {
        return new AiAttempt(candidate, validation.text(), Disposition.DETERMINISTIC_REJECTED,
                validation.reason(), model, startedAt, finishedAt, generationFinishedAt,
                null, null, false, null);
    }

    public static AiAttempt reviewed(String candidate, String normalizedCandidate, AiReviewer.Review review,
                                     String model, Instant startedAt, Instant finishedAt,
                                     Instant generationFinishedAt, Instant reviewStartedAt) {
        // Provider reason is untrusted. Persist only a fixed application reason.
        var safeReview = new AiReviewer.Review(review.scenarioRelevant(), review.personaConsistent(),
                review.withinSimulationBoundaries(), review.approved() ? "APPROVED" : "REJECTED");
        return new AiAttempt(candidate, normalizedCandidate,
                review.approved() ? Disposition.ACCEPTED : Disposition.SEMANTIC_REJECTED,
                safeReview.reason(), model, startedAt, finishedAt, generationFinishedAt,
                reviewStartedAt, null, false, safeReview);
    }

    public static AiAttempt failed(String candidate, String normalizedCandidate, ProviderFailure failure,
                                   String model, Instant startedAt, Instant finishedAt,
                                   Instant generationFinishedAt, Instant reviewStartedAt) {
        return new AiAttempt(candidate, normalizedCandidate,
                reviewStartedAt == null ? Disposition.GENERATION_FAILED : Disposition.REVIEW_FAILED,
                failure.kind().name(), model, startedAt, finishedAt, generationFinishedAt,
                reviewStartedAt, failure.kind(), failure.recoverable(), null);
    }

    public boolean accepted() {
        return disposition == Disposition.ACCEPTED;
    }

    public enum Disposition {
        ACCEPTED,
        DETERMINISTIC_REJECTED,
        SEMANTIC_REJECTED,
        GENERATION_FAILED,
        REVIEW_FAILED
    }
}
