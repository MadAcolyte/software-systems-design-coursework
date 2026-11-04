package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Assigned analyst operations use persisted authorization and a locked scoped campaign.
 */
public class AnalystSimulationService {
    private final OrganizationRepository repository;
    private final ActorContext actor;
    private final Clock clock;
    private final InitialJobHandoff initialJobs;

    public AnalystSimulationService(OrganizationRepository repository, ActorContext actor, Clock clock) {
        this(repository, actor, clock, (scope, campaign, now) -> scope.createInitialJobs(campaign, now));
    }

    public AnalystSimulationService(OrganizationRepository repository, ActorContext actor, Clock clock,
                                    InitialJobHandoff initialJobs) {
        this.initialJobs = Objects.requireNonNull(initialJobs);
        this.repository = Objects.requireNonNull(repository);
        this.actor = Objects.requireNonNull(actor);
        this.clock = Objects.requireNonNull(clock);
    }

    public AnalystSimulationService(CampaignRepository campaigns, Clock clock, User analyst) {
        this(campaigns.organizationRepository(), ActorContext.from(analyst), clock);
    }

    private static void requireStatus(Campaign c, CampaignStatus expected) {
        if (c.getStatus() != expected) throw new IllegalStateException("Campaign must be " + expected);
    }

    private static long id(Campaign c) {
        if (c == null || c.getId() == null) throw new ResourceNotFoundException();
        return c.getId();
    }

    public List<Campaign> findAssigned(String search, CampaignStatus status) {
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return repository.read(actor.organizationId(), scope -> {
            scope.requireActor(actor, UserRole.CYBERSECURITY_ANALYST);
            return scope.findForAnalyst(actor.userId()).stream()
                    .filter(c -> status == null || c.getStatus() == status)
                    .filter(c -> c.getName().toLowerCase(Locale.ROOT).contains(query)
                            || c.getTemplate().getTitle().toLowerCase(Locale.ROOT).contains(query)).toList();
        });
    }

    public Campaign start(long campaignId) {
        return mutate(campaignId, (scope, c) -> {
            requireStatus(c, CampaignStatus.DRAFT);
            var now = clock.instant();
            CampaignService.startCampaignAt(c, now);
            initialJobs.create(scope, c, now);
        });
    }

    public Campaign resume(long campaignId) {
        return mutate(campaignId, (scope, c) -> {
            requireStatus(c, CampaignStatus.PAUSED);
            CampaignService.startCampaignAt(c, clock.instant());
        });
    }

    public Campaign pause(long campaignId) {
        return mutate(campaignId, (scope, c) -> c.pause());
    }

    public Campaign complete(long campaignId) {
        return mutate(campaignId, (scope, c) -> {
            if (scope.hasUncertainDelivery(campaignId))
                throw new IllegalStateException("Reconcile unknown delivery before completion");
            CampaignService.completeCampaignAt(c, clock.instant());
        });
    }

    private Campaign mutate(long campaignId, java.util.function.BiConsumer<OrganizationRepository.Scope, Campaign> action) {
        return WorkOrdering.campaign(campaignId, () -> repository.inTransaction(actor.organizationId(), scope -> {
            Campaign c = scope.requireAnalystCampaign(actor, campaignId);
            c.getTargets().stream().map(CampaignResult::getId).sorted()
                    .forEach(id -> scope.lockResult(campaignId, id));
            action.accept(scope, c);
            scope.saveCampaign(c);
            return c;
        }));
    }

    public void start(Campaign c) {
        long campaignId = id(c);
        c.setStatus((c.getStatus() == CampaignStatus.PAUSED ? resume(campaignId) : start(campaignId)).getStatus());
    }

    public void pause(Campaign c) {
        c.setStatus(pause(id(c)).getStatus());
    }

    public void complete(Campaign c) {
        Campaign updated = complete(id(c));
        // Retained desktop selections refresh their persisted results on the next read.
        c.setStatus(updated.getStatus());
    }
}
