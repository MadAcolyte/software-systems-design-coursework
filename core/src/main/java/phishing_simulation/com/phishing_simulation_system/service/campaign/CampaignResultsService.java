package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.persistence.ApplicationPersistence;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignReport;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Owner summaries and assigned analyst history; every read and report write stays in organization scope.
 */
public final class CampaignResultsService {
    private final OrganizationRepository repository;
    private final ActorContext actor;
    private final Clock clock;

    public CampaignResultsService(OrganizationRepository repository, ActorContext actor, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.actor = Objects.requireNonNull(actor);
        this.clock = Objects.requireNonNull(clock);
    }

    public CampaignResultsService(CampaignRepository campaigns, ApplicationPersistence work, User viewer, Clock clock) {
        this(campaigns.organizationRepository(), ActorContext.from(viewer), clock);
    }

    private static long id(Campaign c) {
        if (c == null || c.getId() == null) throw new ResourceNotFoundException();
        return c.getId();
    }

    public List<Campaign> visibleCampaigns() {
        return repository.read(actor.organizationId(), scope -> visible(scope));
    }

    private List<Campaign> visible(OrganizationRepository.Scope scope) {
        if (actor.role() == UserRole.CYBERSECURITY_MANAGER) {
            scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            return scope.findForManager(actor.userId());
        }
        scope.requireActor(actor, UserRole.CYBERSECURITY_ANALYST);
        return scope.findForAnalyst(actor.userId());
    }

    private Campaign requireVisible(OrganizationRepository.Scope scope, long id) {
        return actor.role() == UserRole.CYBERSECURITY_MANAGER
                ? scope.requireManagerCampaign(actor, id) : scope.requireAnalystCampaign(actor, id);
    }

    public List<OrganizationRepository.ResultView> results(long campaignId) {
        return repository.read(actor.organizationId(), scope -> {
            requireVisible(scope, campaignId);
            return scope.results(campaignId);
        });
    }

    public List<OrganizationRepository.ConversationView> conversations(long campaignId, long resultId) {
        return repository.read(actor.organizationId(), scope -> {
            scope.requireAnalystCampaign(actor, campaignId);
            scope.result(campaignId, resultId).orElseThrow(ResourceNotFoundException::new);
            return scope.conversations(campaignId, resultId);
        });
    }

    /**
     * Compatibility with deferred desktop entity bindings. HTTP callers use scalar result views above.
     */
    public List<CampaignResult> results(Campaign campaign) {
        return repository.read(actor.organizationId(), scope -> campaign == null
                ? visible(scope).stream().flatMap(c -> c.getTargets().stream()).toList()
                : requireVisible(scope, id(campaign)).getTargets());
    }

    public Optional<CampaignReport> report(Campaign campaign) {
        return repository.read(actor.organizationId(), scope -> {
            scope.requireAnalystCampaign(actor, id(campaign));
            return scope.report(id(campaign));
        });
    }

    public CampaignReport saveDraft(Campaign campaign, String title, String findings, String recommendations) {
        return save(id(campaign), title, findings, recommendations, false);
    }

    public CampaignReport publish(Campaign campaign, String title, String findings, String recommendations) {
        return save(id(campaign), title, findings, recommendations, true);
    }

    private CampaignReport save(long campaignId, String title, String findings, String recommendations, boolean publish) {
        return repository.inTransaction(actor.organizationId(), scope -> {
            Campaign c = scope.requireAnalystCampaign(actor, campaignId);
            CampaignReport report = scope.report(campaignId).orElse(null);
            if (report == null)
                report = new CampaignReport(c, scope.requireActor(actor, UserRole.CYBERSECURITY_ANALYST),
                        title, findings, recommendations, clock.instant());
            else report.update(title, findings, recommendations, clock.instant());
            if (publish) report.publish(clock.instant());
            scope.saveReport(report);
            return report;
        });
    }
}
