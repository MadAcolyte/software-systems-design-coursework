package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.exception.AccessDeniedException;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import jakarta.persistence.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.communication.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import java.util.*;
import java.util.function.Function;

/** Explicit organization predicates run in the database. No unscoped infrastructure capability escapes this adapter. */
public final class JpaOrganizationRepository implements OrganizationRepository {
    private final JpaUnitOfWork work;
    public JpaOrganizationRepository(JpaUnitOfWork work) { this.work = Objects.requireNonNull(work); }

    public <T> T read(long organizationId, Function<Scope,T> action) {
        requireOrganization(organizationId);
        return work.read(em -> action.apply(new Session(em, organizationId, false)));
    }
    public <T> T inTransaction(long organizationId, Function<Scope,T> action) {
        requireOrganization(organizationId);
        return work.inTransaction(em -> action.apply(new Session(em, organizationId, true)));
    }
    private static void requireOrganization(long id) {
        if (id <= 0) throw new IllegalArgumentException("Organization ID is required");
    }

    private record Session(EntityManager em, long organizationId, boolean writable) implements Scope {
        private static final String CAMPAIGN = "select distinct c from Campaign c join fetch c.organization " +
                "join fetch c.manager owner join fetch c.analyst analyst join fetch c.template template " +
                "join fetch template.manager templateOwner left join fetch c.targets r left join fetch r.targetEmployee " +
                "where c.organization.id = :org and owner.organization.id = :org and analyst.organization.id = :org " +
                "and template.organization.id = :org and templateOwner.organization.id = :org";
        private static final String RESULT = "select r from CampaignResult r join fetch r.campaign c " +
                "join fetch r.targetEmployee employee where c.organization.id = :org " +
                "and r.organization.id = :org and employee.organization.id = :org and c.id = :campaign";
        private static final String CONVERSATION = "select v from Conversation v join v.simulation r join r.campaign c " +
                "where c.organization.id = :org and r.organization.id = :org and r.targetEmployee.organization.id = :org " +
                "and v.employee.organization.id = :org and v.analyst.organization.id = :org " +
                "and v.employee.id = r.targetEmployee.id and v.analyst.id = c.analyst.id " +
                "and c.id = :campaign and r.id = :result";

        private <T> TypedQuery<T> query(String jpql, Class<T> type) {
            return em.createQuery(jpql, type).setParameter("org", organizationId);
        }
        public Optional<User> user(long id) {
            return query("select u from User u join fetch u.organization where u.organization.id = :org and u.id = :id", User.class)
                    .setParameter("id", id).getResultStream().findFirst();
        }
        public Optional<User> findByOrganizationAndEmail(String email) {
            if (email == null) return Optional.empty();
            return query("select u from User u join fetch u.organization where u.organization.id = :org and u.email = :email", User.class)
                    .setParameter("email", email.strip().toLowerCase(Locale.ROOT)).getResultStream().findFirst();
        }
        public List<User> users(UserRole role) {
            return query("select u from User u join fetch u.organization where u.organization.id = :org and u.userRole = :role " +
                    "and u.accountStatus = :status order by u.id", User.class)
                    .setParameter("role", role).setParameter("status", AccountStatus.ACTIVE).getResultList();
        }
        public Optional<PhishingTemplate> template(long id) {
            return query("select t from PhishingTemplate t join fetch t.organization join fetch t.manager m " +
                    "where t.organization.id = :org and m.organization.id = :org and t.id = :id", PhishingTemplate.class)
                    .setParameter("id", id).getResultStream().findFirst();
        }
        public List<PhishingTemplate> templates() {
            return query("select t from PhishingTemplate t join fetch t.organization join fetch t.manager m " +
                    "where t.organization.id = :org and m.organization.id = :org order by t.id", PhishingTemplate.class).getResultList();
        }
        private Campaign safeCampaign(Campaign c) {
            // Collection fetches must never silently omit a foreign child and later orphan-delete it.
            for (CampaignResult r : c.getTargets()) {
                if (r.getOrganization().getId() != organizationId || r.getTargetEmployee().getOrganization().getId() != organizationId)
                    throw new ResourceNotFoundException();
            }
            return c;
        }
        public Optional<Campaign> campaign(long id) {
            return query(CAMPAIGN + " and c.id = :id", Campaign.class).setParameter("id", id)
                    .getResultStream().findFirst().map(this::safeCampaign);
        }
        public List<Campaign> findForManager(long managerId) {
            return query(CAMPAIGN + " and owner.id = :actor order by c.id", Campaign.class)
                    .setParameter("actor", managerId).getResultList().stream().map(this::safeCampaign).toList();
        }
        public List<Campaign> findForAnalyst(long analystId) {
            return query(CAMPAIGN + " and analyst.id = :actor order by c.id", Campaign.class)
                    .setParameter("actor", analystId).getResultList().stream().map(this::safeCampaign).toList();
        }
        public User requireActor(ActorContext actor, UserRole role) {
            if (actor.organizationId() != organizationId) throw new AccessDeniedException();
            User user = user(actor.userId()).orElseThrow(ResourceNotFoundException::new);
            if (actor.role() != role || user.getUserRole() != role || user.getAccountStatus() != AccountStatus.ACTIVE)
                throw new AccessDeniedException();
            return user;
        }
        private Campaign authorizedCampaign(ActorContext actor, long id, UserRole role) {
            requireActor(actor, role);
            Campaign c = writable ? lockedCampaign(id) : campaign(id).orElseThrow(ResourceNotFoundException::new);
            long owner = role == UserRole.CYBERSECURITY_MANAGER ? c.getManager().getId() : c.getAnalyst().getId();
            if (owner != actor.userId()) throw new AccessDeniedException();
            return c;
        }
        private Campaign lockedCampaign(long id) {
            Campaign locked = query("select c from Campaign c where c.organization.id = :org and c.id = :id", Campaign.class)
                    .setParameter("id", id).setLockMode(LockModeType.PESSIMISTIC_WRITE)
                    .getResultStream().findFirst().orElseThrow(ResourceNotFoundException::new);
            // Refresh cached state after waiting for a concurrent writer, before authorization or mutation.
            em.refresh(locked);
            return campaign(id).orElseThrow(ResourceNotFoundException::new);
        }
        public Campaign requireManagerCampaign(ActorContext actor, long id) {
            return authorizedCampaign(actor, id, UserRole.CYBERSECURITY_MANAGER);
        }
        public Campaign requireAnalystCampaign(ActorContext actor, long id) {
            return authorizedCampaign(actor, id, UserRole.CYBERSECURITY_ANALYST);
        }
        private ResultView view(CampaignResult r) {
            return new ResultView(r.getId(), r.getCampaign().getId(), r.getTargetEmployee().getId(),
                    r.getState(), r.getOutcome(), r.getSentAt(), r.getCompletedAt());
        }
        public List<ResultView> results(long campaignId) {
            return query(RESULT + " order by r.id", CampaignResult.class).setParameter("campaign", campaignId)
                    .getResultList().stream().map(this::view).toList();
        }
        public Optional<ResultView> result(long campaignId, long resultId) {
            return scopedResult(campaignId, resultId).map(this::view);
        }
        private Optional<CampaignResult> scopedResult(long campaignId, long resultId) {
            return query(RESULT + " and r.id = :result", CampaignResult.class)
                    .setParameter("campaign", campaignId).setParameter("result", resultId).getResultStream().findFirst();
        }
        public CampaignResult lockResult(long campaignId, long resultId) {
            requireWrite();
            // Use a scalar campaign query to avoid locking outer-joined collections on MySQL.
            Campaign c = query("select c from Campaign c where c.organization.id = :org and c.id = :id", Campaign.class)
                    .setParameter("id", campaignId).setLockMode(LockModeType.PESSIMISTIC_WRITE)
                    .getResultStream().findFirst().orElseThrow(ResourceNotFoundException::new);
            em.refresh(c);
            CampaignResult r = scopedResult(c.getId(), resultId).orElseThrow(ResourceNotFoundException::new);
            em.refresh(r, LockModeType.PESSIMISTIC_WRITE);
            if (r.getCampaign().getId() != campaignId || r.getOrganization().getId() != organizationId
                    || r.getTargetEmployee().getOrganization().getId() != organizationId)
                throw new ResourceNotFoundException();
            return r;
        }
        private static final String EVENT = "select e from SimulationEvent e join e.simulation r join r.campaign c " +
                "where e.organization.id = :org and r.organization.id = :org and c.organization.id = :org " +
                "and r.targetEmployee.organization.id = :org and c.id = :campaign and r.id = :result";
        private EventView view(SimulationEvent e) {
            return new EventView(e.getId(), e.getSimulation().getId(), e.getSequenceNumber(), e.getRegisteredAt(),
                    e.getType(), e.getDisposition(), e.getReason(), e.getSource(), e.getDeduplicationKey());
        }
        public List<EventView> events(long campaignId, long resultId) {
            return query(EVENT + " order by e.sequenceNumber", SimulationEvent.class)
                    .setParameter("campaign", campaignId).setParameter("result", resultId)
                    .getResultList().stream().map(this::view).toList();
        }
        public boolean hasEvent(long campaignId, long resultId, SimulationEventType type, String source, String key) {
            return key != null && !query(EVENT + " and e.type = :type and e.source = :source and e.deduplicationKey = :key",
                    SimulationEvent.class).setParameter("campaign", campaignId).setParameter("result", resultId)
                    .setParameter("type", type).setParameter("source", source).setParameter("key", key)
                    .setMaxResults(1).getResultList().isEmpty();
        }
        public EventView appendEvent(CampaignResult result, java.time.Instant registeredAt, SimulationEventType type,
                                     EventDisposition disposition, EventReason reason, String source, String key) {
            requireWrite();
            if (!em.contains(result) || result.getOrganization().getId() != organizationId
                    || !hasWriteLock(result) || !hasWriteLock(result.getCampaign()))
                throw new IllegalStateException("Campaign and simulation locks are required");
            SimulationEvent event = new SimulationEvent(result, result.nextEventSequence(), registeredAt,
                    type, disposition, reason, source, key);
            em.persist(event);
            return view(event);
        }
        private boolean hasWriteLock(Object entity) {
            // Hibernate may promote a versioned row's lock after an automatic flush.
            LockModeType mode = em.getLockMode(entity);
            return mode == LockModeType.PESSIMISTIC_WRITE || mode == LockModeType.PESSIMISTIC_FORCE_INCREMENT;
        }
        private ConversationView view(Conversation v) {
            List<MessageView> messages = query("select m from ChatMessage m left join m.sender sender " +
                    "where m.conversation.id = :conversation and m.conversation.simulation.campaign.organization.id = :org " +
                    "and (sender is null and m.aiSender = true or sender.organization.id = :org " +
                    "and (sender.id = m.conversation.employee.id or sender.id = m.conversation.analyst.id)) order by m.sentAt, m.id",
                    ChatMessage.class).setParameter("conversation", v.getId()).getResultList().stream()
                    .map(m -> new MessageView(m.getId(), m.getSender() == null ? null : m.getSender().getId(),
                            m.isAiSender(), m.getContent(), m.getSentAt())).toList();
            return new ConversationView(v.getId(), v.getSimulation().getId(), v.getEmployee().getId(),
                    v.getAnalyst().getId(), v.getCreatedAt(), messages);
        }
        public List<ConversationView> conversations(long campaignId, long resultId) {
            return query(CONVERSATION + " order by v.id", Conversation.class).setParameter("campaign", campaignId)
                    .setParameter("result", resultId).getResultList().stream().map(this::view).toList();
        }
        public Optional<ConversationView> conversation(long campaignId, long resultId, long conversationId) {
            return query(CONVERSATION + " and v.id = :conversation", Conversation.class)
                    .setParameter("campaign", campaignId).setParameter("result", resultId)
                    .setParameter("conversation", conversationId).getResultStream().findFirst().map(this::view);
        }
        public Optional<MessageView> message(long campaignId, long resultId, long conversationId, long messageId) {
            return query("select m from ChatMessage m join m.conversation v join v.simulation r join r.campaign c " +
                    "left join m.sender sender where c.organization.id = :org and r.organization.id = :org " +
                    "and r.targetEmployee.organization.id = :org and v.employee.organization.id = :org " +
                    "and v.analyst.organization.id = :org and v.employee.id = r.targetEmployee.id " +
                    "and v.analyst.id = c.analyst.id and c.id = :campaign and r.id = :result " +
                    "and v.id = :conversation and m.id = :message " +
                    "and (sender is null and m.aiSender = true or sender.organization.id = :org " +
                    "and (sender.id = v.employee.id or sender.id = v.analyst.id))", ChatMessage.class)
                    .setParameter("campaign", campaignId).setParameter("result", resultId)
                    .setParameter("conversation", conversationId).setParameter("message", messageId)
                    .getResultStream().findFirst().map(m -> new MessageView(m.getId(),
                            m.getSender() == null ? null : m.getSender().getId(), m.isAiSender(), m.getContent(), m.getSentAt()));
        }
        public Optional<CampaignReport> report(long campaignId) {
            return query("select r from CampaignReport r join fetch r.campaign c join fetch r.analyst a " +
                    "where c.organization.id = :org and a.organization.id = :org and a.id = c.analyst.id and c.id = :campaign",
                    CampaignReport.class).setParameter("campaign", campaignId).getResultStream().findFirst();
        }
        private void requireWrite() {
            if (!writable || !em.getTransaction().isActive()) throw new IllegalStateException("Write transaction is required");
        }
        public void saveCampaign(Campaign c) {
            requireWrite();
            if (c.getOrganization().getId() != organizationId) throw new ResourceNotFoundException();
            user(c.getManager().getId()).orElseThrow(ResourceNotFoundException::new);
            user(c.getAnalyst().getId()).orElseThrow(ResourceNotFoundException::new);
            template(c.getTemplate().getId()).orElseThrow(ResourceNotFoundException::new);
            for (CampaignResult r : c.getTargets()) {
                user(r.getTargetEmployee().getId()).orElseThrow(ResourceNotFoundException::new);
                if (r.getCampaign() != c) throw new ResourceNotFoundException();
            }
            if (c.getId() == null) em.persist(c);
            else if (!em.contains(c) || campaign(c.getId()).isEmpty()) throw new ResourceNotFoundException();
        }
        public void deleteCampaign(long campaignId) {
            requireWrite();
            em.remove(lockedCampaign(campaignId));
        }
        public void saveReport(CampaignReport report) {
            requireWrite();
            Campaign c = campaign(report.getCampaign().getId()).orElseThrow(ResourceNotFoundException::new);
            if (!c.getAnalyst().getId().equals(report.getAnalyst().getId())) throw new ResourceNotFoundException();
            if (report.getId() == null) em.persist(report);
            else if (!em.contains(report)) throw new ResourceNotFoundException();
        }
        public void createInitialJobs(Campaign campaign, java.time.Instant now) {
            requireWrite();
            if (!em.contains(campaign) || campaign.getOrganization().getId() != organizationId)
                throw new ResourceNotFoundException();
            // Hibernate can downgrade reported lock modes after a flush; reassert without
            // refreshing away the activation mutations made in this same transaction.
            em.lock(campaign, LockModeType.PESSIMISTIC_WRITE);
            campaign.getTargets().stream().sorted(java.util.Comparator.comparing(CampaignResult::getId))
                    .forEach(r -> em.lock(r, LockModeType.PESSIMISTIC_WRITE));
            JpaDurableWorkRepository.initial(em, campaign, now);
        }
        public boolean hasUncertainDelivery(long campaignId) {
            campaign(campaignId).orElseThrow(ResourceNotFoundException::new);
            return !WorkSql.rows(em,"select j.id from OutboundJob j join CampaignResult r on r.id=j.simulation_id and r.organization_id=j.organization_id where j.organization_id=? and r.campaign_id=? and j.state in ('SENDING','UNCERTAIN') limit 1",
                    organizationId,campaignId).isEmpty();
        }
    }
}
