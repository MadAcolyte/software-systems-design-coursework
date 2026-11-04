package phishing_simulation.com.phishing_simulation_system.service.messaging;

import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import phishing_simulation.com.phishing_simulation_system.ai.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ChatMessage;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ConversationType;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Consumer;

// Integration entry points retained until the corresponding UI or provider is connected.
@SuppressWarnings("unused")
public class ChatbotService {
    private final AiClient aiClient;
    private final Clock clock;
    private DurableWorkRepository work;
    private ReplyDispatch dispatch;
    private Runnable outsideTransaction;
    private Consumer<CrashPoint> crash;

    public ChatbotService(AiClient aiClient, Clock clock) {
        this.aiClient = Objects.requireNonNull(aiClient, "AI client is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    /**
     * Worker entry; repository calls commit before either provider is invoked.
     */
    public ChatbotService(AiClient client, Clock clock, DurableWorkRepository work, ReplyDispatch dispatch,
                          Runnable outsideTransaction, Consumer<CrashPoint> crash) {
        this(client, clock);
        this.work = Objects.requireNonNull(work);
        this.dispatch = Objects.requireNonNull(dispatch);
        this.outsideTransaction = Objects.requireNonNull(outsideTransaction);
        this.crash = Objects.requireNonNull(crash);
    }

    private static void requireCurrentTime(Conversation conversation, CampaignResult result, Instant now) {
        if (now.isBefore(conversation.getCreatedAt()) || now.isBefore(result.getLastObservedAt())
                || conversation.getMessages().stream().anyMatch(existing -> now.isBefore(existing.getSentAt()))) {
            throw new IllegalArgumentException("Message time cannot precede the conversation history");
        }
    }

    public boolean processReply(Scope scope, String inboundId) {
        if (work == null) throw new IllegalStateException("Durable worker dependencies required");
        outsideTransaction.run();
        var input = work.inputs(scope).stream().filter(i -> i.id().equals(inboundId))
                .findFirst().orElseThrow(ResourceNotFoundException::new);
        if (input.processing() == null) return false; // Only safely correlated employee input.
        var saved = work.jobs(scope).stream().filter(j -> inboundId.equals(j.inboundId())).findFirst();
        if (saved.isPresent()) return dispatch.send(scope, saved.get().id());
        var claim = work.claimReply(scope, inboundId, clock.instant(), Duration.ofMinutes(5), aiClient.model());
        if (claim.isEmpty()) return false;
        crash.accept(CrashPoint.AFTER_CLAIM);
        AiAttempt attempt;
        Instant started = clock.instant();
        try {
            var request = new AiRequestFactory().build(scope, work.replyContext(scope, inboundId));
            outsideTransaction.run();
            attempt = Objects.requireNonNull(generateReply(request));
        } catch (RuntimeException failure) {
            attempt = new AiAttempt(null, null, AiAttempt.Disposition.GENERATION_FAILED, "MALFORMED",
                    aiClient.model(), started, clock.instant(), null, null, ProviderFailure.Kind.MALFORMED, false, null);
        }
        crash.accept(CrashPoint.AFTER_GENERATION);
        var job = work.completeReply(scope, inboundId, claim.get().claimToken(), attempt, clock.instant());
        crash.accept(CrashPoint.AFTER_CANDIDATE_COMMIT);
        return job.isPresent() && dispatch.send(scope, job.get().id());
    }

    /**
     * Employee engagement is recorded even if the AI provider later fails.
     */
    // Callers may use the created entity when composing domain operations.
    @SuppressWarnings("UnusedReturnValue")
    public ChatMessage sendEmployeeMessage(Conversation conversation, User employee, String message) {
        Objects.requireNonNull(conversation, "Conversation is required");
        Objects.requireNonNull(employee, "Employee is required");
        if (!conversation.getEmployee().sameIdentityAs(employee)) {
            throw new IllegalArgumentException("Only the target employee can message the simulated sender");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Employee message is required");
        }
        Instant now = clock.instant();
        if (conversation.getType() != ConversationType.SIMULATION)
            throw new IllegalArgumentException("Employee input requires a simulation conversation");
        CampaignResult result = conversation.getSimulation();
        requireCurrentTime(conversation, result, now);
        ChatMessage submitted = conversation.addHumanMessage(employee, message, now);
        result.recordAiEngaged(now);
        return submitted;
    }

    /**
     * Returns validation evidence only. Durable orchestration persists it before dispatch (task16).
     */
    public AiAttempt generateReply(AiRequest request) {
        return aiClient.generateReply(request);
    }

    public enum CrashPoint {AFTER_CLAIM, AFTER_GENERATION, AFTER_CANDIDATE_COMMIT}

    @FunctionalInterface
    public interface ReplyDispatch {
        boolean send(Scope scope, String jobId);
    }
}
