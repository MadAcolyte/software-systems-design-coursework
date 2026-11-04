package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.FieldValidationException;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.template.TemplateService;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignSchedule;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Manager setup: stored selections and ownership are revalidated in the same scoped transaction.
 */
public class SimulationAssignmentService {
    private final OrganizationRepository repository;
    private final ActorContext actor;
    private final Clock clock;

    public SimulationAssignmentService(OrganizationRepository repository, ActorContext actor, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.actor = Objects.requireNonNull(actor);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Retained desktop composition; all operations still use the scoped contract.
     */
    public SimulationAssignmentService(CampaignRepository campaigns, UserRepository users,
                                       TemplateService templates, Clock clock, User manager) {
        this(campaigns.organizationRepository(), ActorContext.from(manager), clock);
    }

    private static void validateName(String name) {
        if (name == null || name.isBlank() || name.length() > 255)
            throw new FieldValidationException("name", "Use 1-255 characters with a nonblank name");
    }

    private static void requireDraft(Campaign c) {
        if (c.getStatus() != CampaignStatus.DRAFT)
            throw new IllegalStateException("Only draft assignments can be edited or deleted");
    }

    private static String query(String s) {
        return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
    }

    private static long id(User u) {
        if (u == null || u.getId() == null) throw new ResourceNotFoundException();
        return u.getId();
    }

    private static long id(PhishingTemplate t) {
        if (t == null || t.getId() == null) throw new ResourceNotFoundException();
        return t.getId();
    }

    private static long id(Campaign c) {
        if (c == null || c.getId() == null) throw new ResourceNotFoundException();
        return c.getId();
    }

    private static List<Long> ids(List<User> users) {
        return users == null ? null : users.stream().map(SimulationAssignmentService::id).toList();
    }

    public List<Campaign> findAssignments(String search, CampaignStatus status) {
        String query = query(search);
        return repository.read(actor.organizationId(), scope -> {
            scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            return scope.findForManager(actor.userId()).stream()
                    .filter(c -> status == null || c.getStatus() == status)
                    .filter(c -> query(c.getName()).contains(query) || query(c.getTemplate().getTitle()).contains(query)
                            || query(c.getAnalyst().getFullName()).contains(query)).toList();
        });
    }

    public List<User> findUsers(UserRole role, String search) {
        String query = query(search);
        return repository.read(actor.organizationId(), scope -> {
            scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            if (role != UserRole.CYBERSECURITY_ANALYST && role != UserRole.EMPLOYEE)
                throw new FieldValidationException("role", "Choose CYBERSECURITY_ANALYST or EMPLOYEE");
            return scope.users(role).stream().filter(u -> query(u.getFullName()).contains(query)
                    || query(u.getEmail()).contains(query)).toList();
        });
    }

    public List<PhishingTemplate> findTemplates() {
        return repository.read(actor.organizationId(), scope -> {
            scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            return scope.templates();
        });
    }

    public Campaign create(String name, long templateId, long analystId, Instant start, Instant end, List<Long> employeeIds) {
        return repository.inTransaction(actor.organizationId(), scope -> {
            User manager = scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            validateName(name);
            Selections selected = selections(scope, templateId, analystId, employeeIds);
            Campaign c = new Campaign(name, selected.template(), manager, selected.analyst(), schedule(start, end), clock.instant());
            selected.employees().forEach(e -> c.addTarget(e, start));
            scope.saveCampaign(c);
            return c;
        });
    }

    public Campaign update(long campaignId, String name, long templateId, long analystId,
                           Instant start, Instant end, List<Long> employeeIds) {
        return repository.inTransaction(actor.organizationId(), scope -> {
            Campaign c = scope.requireManagerCampaign(actor, campaignId);
            requireDraft(c);
            validateName(name);
            Selections selected = selections(scope, templateId, analystId, employeeIds);
            c.updateDraft(name, selected.template(), selected.analyst(), schedule(start, end), selected.employees());
            scope.saveCampaign(c);
            return c;
        });
    }

    public void delete(long campaignId) {
        repository.inTransaction(actor.organizationId(), scope -> {
            Campaign c = scope.requireManagerCampaign(actor, campaignId);
            requireDraft(c);
            scope.deleteCampaign(c.getId());
            return null;
        });
    }

    public Campaign create(String name, PhishingTemplate template, User analyst, Instant start, Instant end, List<User> employees) {
        return create(name, id(template), id(analyst), start, end, ids(employees));
    }

    public void update(Campaign campaign, String name, PhishingTemplate template, User analyst,
                       Instant start, Instant end, List<User> employees) {
        update(id(campaign), name, id(template), id(analyst), start, end, ids(employees));
        // Preserve the retained desktop's local selection after the transaction succeeds.
        campaign.updateDraft(name, template, analyst, new CampaignSchedule(start, end), employees);
    }

    public void delete(Campaign campaign) {
        delete(id(campaign));
    }

    private Selections selections(OrganizationRepository.Scope scope, long templateId, long analystId, List<Long> employeeIds) {
        PhishingTemplate template = scope.template(templateId).orElseThrow(ResourceNotFoundException::new);
        User analyst = selectedUser(scope, analystId, UserRole.CYBERSECURITY_ANALYST);
        if (employeeIds == null || employeeIds.isEmpty())
            throw new FieldValidationException("employeeIds", "Select at least one employee");
        if (new HashSet<>(employeeIds).size() != employeeIds.size())
            throw new FieldValidationException("employeeIds", "Select each employee only once");
        List<User> employees = employeeIds.stream().map(id -> {
            if (id == null) throw new ResourceNotFoundException();
            return selectedUser(scope, id, UserRole.EMPLOYEE);
        }).toList();
        return new Selections(template, analyst, employees);
    }

    private User selectedUser(OrganizationRepository.Scope scope, long id, UserRole role) {
        User user = scope.user(id).orElseThrow(ResourceNotFoundException::new);
        if (user.getUserRole() != role || user.getAccountStatus() != AccountStatus.ACTIVE)
            throw new FieldValidationException(role == UserRole.EMPLOYEE ? "employeeIds" : "analystId", "Choose an existing active " + role);
        return user;
    }

    private CampaignSchedule schedule(Instant start, Instant end) {
        if (start == null || start.isBefore(clock.instant()))
            throw new FieldValidationException("startsAt", "Choose a present or future UTC start");
        if (end == null || !end.isAfter(start))
            throw new FieldValidationException("endsAt", "End must be after start");
        return new CampaignSchedule(start, end);
    }

    public List<Campaign> listCampaigns() {
        return repository.read(actor.organizationId(), scope -> {
            if (actor.role() == UserRole.CYBERSECURITY_ANALYST) {
                scope.requireActor(actor, UserRole.CYBERSECURITY_ANALYST);
                return scope.findForAnalyst(actor.userId());
            }
            scope.requireActor(actor, UserRole.CYBERSECURITY_MANAGER);
            return scope.findForManager(actor.userId());
        });
    }

    public Campaign readCampaign(long id) {
        return repository.read(actor.organizationId(), scope -> actor.role() == UserRole.CYBERSECURITY_ANALYST
                ? scope.requireAnalystCampaign(actor, id) : scope.requireManagerCampaign(actor, id));
    }

    private record Selections(PhishingTemplate template, User analyst, List<User> employees) {
    }
}
