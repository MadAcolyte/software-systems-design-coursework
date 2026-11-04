package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.template.TemplateService;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaCampaignRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaPhishingTemplateRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUserRepository;
import phishing_simulation.com.phishing_simulation_system.support.JpaTestDatabase;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SimulationAssignmentServiceTest {
    private final Instant now = Instant.parse("2026-10-08T08:00:00Z");
    private final JpaTestDatabase database = new JpaTestDatabase();
    private final JpaCampaignRepository repository = new JpaCampaignRepository(database.work());
    private final JpaUserRepository users = new JpaUserRepository(database.work());
    private final TemplateService templates = new TemplateService(new JpaPhishingTemplateRepository(database.work()));
    private final User manager = user("manager", UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user("analyst", UserRole.CYBERSECURITY_ANALYST);
    private final User employee = user("employee", UserRole.EMPLOYEE);
    private final PhishingTemplate template = templates.create("Awareness", "Notice", "<p>Training</p>", null, 1, manager);
    private final SimulationAssignmentService service = new SimulationAssignmentService(
            repository.organizationRepository(), ActorContext.from(manager), Clock.fixed(now, ZoneOffset.UTC));

    private final CampaignService lifecycle = new CampaignService(repository, Clock.fixed(now, ZoneOffset.UTC));

    @AfterEach
    void closeDatabase() {
        database.close();
    }

    private User user(String name, UserRole role) {
        User user = new User(name, "Preview", name + "@example.invalid", "test-hash",
                role, Instant.EPOCH, AccountStatus.ACTIVE);
        user.assignOrganization(database.organization());
        users.save(user);
        return user;
    }

    private Campaign create() {
        return service.create("October check", template.getId(), analyst.getId(), now, now.plusSeconds(3600), List.of(employee.getId()));
    }

    @Test
    void createsUpdatesSearchesAndDeletesDraft() {
        Campaign campaign = create();
        assertEquals(manager.getId(), campaign.getManager().getId());
        assertEquals(analyst.getId(), campaign.getAnalyst().getId());
        assertEquals(1, campaign.getTargets().size());
        assertSame(campaign, campaign.getTargets().getFirst().getCampaign());
        assertEquals(campaign.getId(), service.findAssignments(" AWARENESS ", CampaignStatus.DRAFT).getFirst().getId());
        assertEquals(campaign.getId(), service.findAssignments("analyst", null).getFirst().getId());
        assertTrue(service.findAssignments("missing", null).isEmpty());
        assertTrue(service.findAssignments("", CampaignStatus.ACTIVE).isEmpty());

        User second = user("second", UserRole.EMPLOYEE);
        service.update(campaign, "Updated", template, analyst, now, now.plusSeconds(7200), List.of(second));
        assertEquals("Updated", campaign.getName());
        assertSame(second, campaign.getTargets().getFirst().getTargetEmployee());
        assertSame(campaign, campaign.getTargets().getFirst().getCampaign());
        service.delete(campaign);
        assertTrue(repository.findAll().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.delete(campaign));
    }

    @Test
    void editingDraftPreservesRetainedTargetIdentityUnderUniqueConstraint() {
        Campaign campaign = create();
        Long resultId = campaign.getTargets().getFirst().getId();
        service.update(campaign, "Rescheduled", template, analyst, now.plusSeconds(30), now.plusSeconds(3600), List.of(employee));
        Campaign reloaded = repository.findAll().getFirst();
        assertEquals(1, reloaded.getTargets().size());
        assertEquals(resultId, reloaded.getTargets().getFirst().getId());
        assertEquals(now.plusSeconds(30), reloaded.getTargets().getFirst().getScheduledFor());
    }

    @Test
    void invalidInputDoesNotSaveOrPartiallyUpdate() {
        assertThrows(IllegalArgumentException.class, () -> service.create(
                "Invalid", template, analyst, now, now.plusSeconds(60), List.of(employee, employee)));
        assertTrue(repository.findAll().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.create(
                "Invalid", template, employee, now, now.plusSeconds(60), List.of(employee)));
        assertThrows(IllegalArgumentException.class, () -> service.create(
                "Invalid", template, analyst, now, now.plusSeconds(60), List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.create(
                "Invalid", template, analyst, now.minusSeconds(60), now, List.of(employee)));
        assertThrows(IllegalArgumentException.class, () -> service.create(
                "Invalid", template, analyst, now, now, List.of(employee)));
        Campaign campaign = create();
        CampaignResult original = campaign.getTargets().getFirst();
        assertThrows(IllegalArgumentException.class, () -> service.update(
                campaign, "", template, analyst, now, now.plusSeconds(60), List.of(employee)));
        assertEquals("October check", campaign.getName());
        assertSame(original, campaign.getTargets().getFirst());
    }

    @Test
    void startsPausesResumesAndCompletesWithDraftRestrictions() {
        Campaign campaign = create();
        long id = campaign.getId();
        AnalystSimulationService assigned = new AnalystSimulationService(repository, Clock.fixed(now, ZoneOffset.UTC), analyst);
        assertEquals(CampaignStatus.ACTIVE, assigned.start(id).getStatus());
        assertThrows(IllegalStateException.class, () -> service.delete(campaign));
        assertThrows(IllegalStateException.class, () -> service.update(
                campaign, "Changed", template, analyst, now, now.plusSeconds(60), List.of(employee)));
        assertEquals(CampaignStatus.PAUSED, assigned.pause(id).getStatus());
        assertThrows(IllegalStateException.class, () -> assigned.start(id));
        assertEquals(CampaignStatus.ACTIVE, assigned.resume(id).getStatus());
        Campaign completed = assigned.complete(id);
        assertEquals(CampaignStatus.COMPLETED, completed.getStatus());
        assertEquals(now, completed.getCompletedAt());
        assertEquals(CampaignCompletionReason.ADMINISTRATIVE_COMPLETION, completed.getCompletionReason());
        assertNotNull(completed.getTargets().getFirst().getCompletedAt());
        assertThrows(IllegalStateException.class, () -> assigned.start(id));
        assertThrows(IllegalStateException.class, () -> assigned.pause(id));
    }

    @Test
    void rejectsStartOutsideScheduleAndUpdatingWithInactiveSelections() {
        Campaign future = service.create("Future", template, analyst,
                now.plusSeconds(60), now.plusSeconds(120), List.of(employee));
        assertThrows(IllegalStateException.class, () -> lifecycle.start(future));
        assertEquals(CampaignStatus.DRAFT, future.getStatus());
        Campaign campaign = create();
        employee.disableAccount();
        users.save(employee);
        assertTrue(service.findUsers(UserRole.EMPLOYEE, "").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.update(campaign, "Updated", template, analyst, now, now.plusSeconds(60), List.of(employee)));
        assertEquals(CampaignStatus.DRAFT, campaign.getStatus());
        employee.setAccountStatus(AccountStatus.ACTIVE);
        users.save(employee);
        analyst.disableAccount();
        users.save(analyst);
        assertThrows(IllegalArgumentException.class, () -> service.update(campaign, "Updated", template, analyst, now, now.plusSeconds(60), List.of(employee)));
    }

    @Test
    void restrictsAssignmentsToTheirManager() {
        Campaign campaign = create();
        User otherManager = user("other", UserRole.CYBERSECURITY_MANAGER);
        SimulationAssignmentService other = new SimulationAssignmentService(
                repository, users, templates, Clock.fixed(now, ZoneOffset.UTC), otherManager);
        assertTrue(other.findAssignments("", null).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> other.delete(campaign));
        assertThrows(IllegalArgumentException.class, () -> other.update(
                campaign, "Updated", template, analyst, now, now.plusSeconds(60), List.of(employee)));
        assertEquals(employee.getId(), service.findUsers(UserRole.EMPLOYEE, " EMPLOYEE ").getFirst().getId());
    }
}
