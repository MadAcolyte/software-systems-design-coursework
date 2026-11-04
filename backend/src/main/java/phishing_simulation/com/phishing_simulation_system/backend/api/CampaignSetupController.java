package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.CampaignInput;
import phishing_simulation.com.phishing_simulation_system.api.CampaignView;
import phishing_simulation.com.phishing_simulation_system.api.TemplateSummary;
import phishing_simulation.com.phishing_simulation_system.api.UserSummary;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.FieldValidationException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationAssignmentService;

import java.net.URI;
import java.time.Clock;
import java.util.List;

@RestController
@RequestMapping("/api")
public class CampaignSetupController {
    private final OrganizationRepository repository;
    private final Clock clock;

    public CampaignSetupController(EntityManagerFactory factory, Clock clock) {
        repository = new JpaOrganizationRepository(new JpaUnitOfWork(factory));
        this.clock = clock;
    }

    private static long requiredId(Long id, String field) {
        if (id == null) throw new FieldValidationException(field, "An ID is required");
        return id;
    }

    static CampaignView view(Campaign c) {
        return new CampaignView(c.getId(), c.getName(), c.getStatus(), c.getTemplate().getId(), c.getManager().getId(),
                c.getAnalyst().getId(), c.getSchedule().getStartsAt(), c.getSchedule().getEndsAt(), c.getCreatedAt(),
                c.getTargets().stream().map(r -> r.getTargetEmployee().getId()).toList(), c.getCompletedAt(), c.getCompletionReason());
    }

    private SimulationAssignmentService service(ActorContext actor) {
        return new SimulationAssignmentService(repository, actor, clock);
    }

    @GetMapping("/users")
    List<UserSummary> users(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor,
                            @RequestParam("role") UserRole role,
                            @RequestParam(value = "search", required = false) String search) {
        return service(actor).findUsers(role, search).stream()
                .map(u -> new UserSummary(u.getId(), u.getFullName(), u.getEmail(), u.getUserRole())).toList();
    }

    @GetMapping("/templates")
    List<TemplateSummary> templates(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor) {
        return service(actor).findTemplates().stream().map(t -> new TemplateSummary(t.getId(), t.getTitle(),
                t.getSubjectLine(), t.getComplexityLevel(), t.getScenario(), t.getPersona())).toList();
    }

    @GetMapping("/campaigns")
    List<CampaignView> campaigns(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor) {
        return service(actor).listCampaigns().stream().map(CampaignSetupController::view).toList();
    }

    @GetMapping("/campaigns/{id}")
    CampaignView campaign(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return view(service(actor).readCampaign(id));
    }

    @PostMapping("/campaigns")
    ResponseEntity<CampaignView> create(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor,
                                        @RequestBody CampaignInput input) {
        Campaign c = service(actor).create(input.name(), requiredId(input.templateId(), "templateId"),
                requiredId(input.analystId(), "analystId"), input.startsAt(), input.endsAt(), input.employeeIds());
        return ResponseEntity.created(URI.create("/api/campaigns/" + c.getId())).body(view(c));
    }

    @PutMapping("/campaigns/{id}")
    CampaignView update(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id,
                        @RequestBody CampaignInput input) {
        return view(service(actor).update(id, input.name(), requiredId(input.templateId(), "templateId"),
                requiredId(input.analystId(), "analystId"), input.startsAt(), input.endsAt(), input.employeeIds()));
    }

    @DeleteMapping("/campaigns/{id}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        service(actor).delete(id);
    }
}
