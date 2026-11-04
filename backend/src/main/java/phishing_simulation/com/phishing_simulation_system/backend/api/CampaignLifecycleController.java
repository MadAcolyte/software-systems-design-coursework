package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.CampaignView;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.campaign.AnalystSimulationService;
import phishing_simulation.com.phishing_simulation_system.service.campaign.InitialJobHandoff;

import java.time.Clock;

@RestController
@RequestMapping("/api/campaigns/{id}")
public class CampaignLifecycleController {
    private final OrganizationRepository repository;
    private final Clock clock;
    private final InitialJobHandoff jobs;

    public CampaignLifecycleController(EntityManagerFactory factory, Clock clock, ObjectProvider<InitialJobHandoff> jobs) {
        this.repository = new JpaOrganizationRepository(new JpaUnitOfWork(factory));
        this.clock = clock;
        this.jobs = jobs.getIfAvailable(() -> (scope, campaign, now) -> scope.createInitialJobs(campaign, now));
    }

    private AnalystSimulationService service(ActorContext actor) {
        return new AnalystSimulationService(repository, actor, clock, jobs);
    }

    @PostMapping("/start")
    CampaignView start(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return CampaignSetupController.view(service(actor).start(id));
    }

    @PostMapping("/pause")
    CampaignView pause(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return CampaignSetupController.view(service(actor).pause(id));
    }

    @PostMapping("/resume")
    CampaignView resume(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return CampaignSetupController.view(service(actor).resume(id));
    }

    @PostMapping("/complete")
    CampaignView complete(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return CampaignSetupController.view(service(actor).complete(id));
    }
}
