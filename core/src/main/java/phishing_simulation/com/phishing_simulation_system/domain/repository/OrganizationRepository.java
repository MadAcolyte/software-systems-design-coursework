package phishing_simulation.com.phishing_simulation_system.domain.repository;

import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/**
 * Tenant-facing persistence. Each callback has an explicit, immutable organization scope.
 * Implementations must query with that predicate, including every joined association.
 * No raw find/getReference, global discovery, or detached-entity merge is exposed.
 */
public interface OrganizationRepository {
    <T> T read(long organizationId, Function<Scope, T> action);
    <T> T inTransaction(long organizationId, Function<Scope, T> action);

    interface Scope {
        Optional<User> user(long id);
        Optional<User> findByOrganizationAndEmail(String email);
        List<User> users(UserRole role);
        Optional<PhishingTemplate> template(long id);
        List<PhishingTemplate> templates();
        Optional<Campaign> campaign(long id);
        List<Campaign> findForManager(long managerId);
        List<Campaign> findForAnalyst(long analystId);
        User requireActor(ActorContext actor, UserRole role);
        Campaign requireManagerCampaign(ActorContext actor, long campaignId);
        Campaign requireAnalystCampaign(ActorContext actor, long campaignId);
        List<ResultView> results(long campaignId);
        Optional<ResultView> result(long campaignId, long resultId);
        /** Requires a write transaction. Lock campaign first, then result, consistently with lifecycle operations. */
        CampaignResult lockResult(long campaignId, long resultId);
        List<EventView> events(long campaignId, long resultId);
        boolean hasEvent(long campaignId, long resultId, SimulationEventType type, String source, String key);
        /** Append only, on a managed result locked in this transaction. */
        EventView appendEvent(CampaignResult result, Instant registeredAt, SimulationEventType type,
                              EventDisposition disposition, EventReason reason, String source, String key);
        List<ConversationView> conversations(long campaignId, long resultId);
        Optional<ConversationView> conversation(long campaignId, long resultId, long conversationId);
        Optional<MessageView> message(long campaignId, long resultId, long conversationId, long messageId);
        Optional<CampaignReport> report(long campaignId);
        void saveCampaign(Campaign campaign);
        void deleteCampaign(long campaignId);
        void saveReport(CampaignReport report);
        /** Atomic activation handoff; requires campaign and result locks. */
        void createInitialJobs(Campaign campaign, Instant now);
        /** Unknown delivery must be reconciled before classifying unresolved results as unsent. */
        boolean hasUncertainDelivery(long campaignId);
    }

    /** Explicit scalar mappings prevent accidental navigation of deferred or foreign associations. */
    record ResultView(long id, long campaignId, long employeeId, SimulationState state,
                      SimulationOutcome outcome, Instant sentAt, Instant completedAt) {}
    record EventView(long id, long resultId, long sequence, Instant registeredAt, SimulationEventType type,
                     EventDisposition disposition, EventReason reason, String source, String deduplicationKey) {}
    record MessageView(long id, Long senderId, boolean aiSender, String content, Instant sentAt) {}
    record ConversationView(long id, long resultId, long employeeId, long analystId,
                            Instant createdAt, List<MessageView> messages) {
        public ConversationView { messages = List.copyOf(messages); }
    }
}
