package phishing_simulation.com.phishing_simulation_system.service.campaign;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.SimulationState;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ConversationType;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaOrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.AccessDeniedException;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.extension.ExtendWith(phishing_simulation.com.phishing_simulation_system.support.ConsoleTestReporter.class)
class OrganizationIsolationTest {
    private final Clock clock = Clock.fixed(TwoOrganizationFixture.NOW, ZoneOffset.UTC);
    private final Instant start = TwoOrganizationFixture.NOW.plusSeconds(3600);
    private final Instant end = start.plusSeconds(3600);
    private TwoOrganizationFixture db;
    private JpaUnitOfWork work;
    private OrganizationRepository repository;
    private ActorContext managerA, analystA, managerB, analystB;
    private long orgA, orgB, campaignA, campaignB, templateA, templateB, employeeA, employeeB, resultA, resultB;

    @BeforeEach
    void setup() {
        db = new TwoOrganizationFixture();
        work = new JpaUnitOfWork(db.factory);
        repository = new JpaOrganizationRepository(work);
        orgA = organization("a");
        orgB = organization("b");
        managerA = actor(orgA, "manager@a.example.invalid");
        analystA = actor(orgA, "analyst@a.example.invalid");
        managerB = actor(orgB, "manager@b.example.invalid");
        analystB = actor(orgB, "analyst@b.example.invalid");
        Campaign a = repository.read(orgA, s -> s.findForManager(managerA.userId()).getFirst());
        Campaign b = repository.read(orgB, s -> s.findForManager(managerB.userId()).getFirst());
        campaignA = a.getId();
        campaignB = b.getId();
        templateA = a.getTemplate().getId();
        templateB = b.getTemplate().getId();
        employeeA = a.getTargets().getFirst().getTargetEmployee().getId();
        employeeB = b.getTargets().getFirst().getTargetEmployee().getId();
        resultA = a.getTargets().getFirst().getId();
        resultB = b.getTargets().getFirst().getId();
    }

    @AfterEach
    void close() {
        db.close();
    }

    private long organization(String code) {
        return work.read(em -> em.createQuery("select o.id from Organization o where o.code = :code", Long.class)
                .setParameter("code", code).getSingleResult());
    }

    private ActorContext actor(long org, String email) {
        return repository.read(org, s -> ActorContext.from(s.findByOrganizationAndEmail(email).orElseThrow()));
    }

    private SimulationAssignmentService manager(ActorContext actor) {
        return new SimulationAssignmentService(repository, actor, clock);
    }

    private AnalystSimulationService analyst(ActorContext actor) {
        return new AnalystSimulationService(repository, actor, Clock.fixed(start, ZoneOffset.UTC));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Paieška pagal sąrašus, ID ir el. paštą grąžina tik savo organizacijos duomenis")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void predicatesIsolateListsIdsAndNormalizedEmails() {
        repository.read(orgA, s -> {
            assertTrue(s.user(employeeB).isEmpty());
            assertTrue(s.template(templateB).isEmpty());
            assertTrue(s.campaign(campaignB).isEmpty());
            assertTrue(s.campaign(Long.MAX_VALUE).isEmpty());
            assertTrue(s.findForManager(managerB.userId()).isEmpty());
            assertTrue(s.findForAnalyst(analystB.userId()).isEmpty());
            assertEquals(managerA.userId(), s.findByOrganizationAndEmail(" MANAGER@A.EXAMPLE.INVALID ").orElseThrow().getId());
            assertTrue(s.findByOrganizationAndEmail("manager@b.example.invalid").isEmpty());
            assertTrue(s.users(UserRole.EMPLOYEE).stream().allMatch(u -> u.getOrganization().getId() == orgA));
            assertTrue(s.templates().stream().allMatch(t -> t.getOrganization().getId() == orgA));
            return null;
        });
        assertEquals(List.of(campaignA), manager(managerA).findAssignments("", null).stream().map(Campaign::getId).toList());
        assertEquals(List.of(campaignB), analyst(analystB).findAssigned("", null).stream().map(Campaign::getId).toList());
        work.inTransaction(em -> {
            User a = new User(em.find(Organization.class, orgA), "Shared", "A", "shared@example.invalid", "hash",
                    UserRole.EMPLOYEE, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE);
            User b = new User(em.find(Organization.class, orgB), "Shared", "B", "shared@example.invalid", "hash",
                    UserRole.EMPLOYEE, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE);
            em.persist(a);
            em.persist(b);
            return null;
        });
        assertNotEquals(repository.<Long>read(orgA, s -> s.findByOrganizationAndEmail("shared@example.invalid").orElseThrow().getId()),
                repository.<Long>read(orgB, s -> s.findByOrganizationAndEmail("shared@example.invalid").orElseThrow().getId()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Kitos organizacijos šablonas, analitikas ar gavėjas neleidžia sukurti arba pakeisti kampanijos; esami gavėjai išlieka")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void foreignSelectionsRejectCreateAndWholeUpdateBeforeReplacingTargets() {
        long campaignsBefore = db.count("Campaign"), resultsBefore = db.count("CampaignResult");
        List<Long> originalTargets = repository.read(orgA, s -> s.results(campaignA).stream().map(OrganizationRepository.ResultView::id).toList());
        SimulationAssignmentService manager = manager(managerA);
        assertThrows(ResourceNotFoundException.class, () -> manager.create("foreign template", templateB, analystA.userId(), start, end, List.of(employeeA)));
        assertThrows(ResourceNotFoundException.class, () -> manager.create("foreign analyst", templateA, analystB.userId(), start, end, List.of(employeeA)));
        assertThrows(ResourceNotFoundException.class, () -> manager.create("mixed", templateA, analystA.userId(), start, end, List.of(employeeA, employeeB)));
        assertThrows(ResourceNotFoundException.class, () -> manager.update(campaignA, "mixed", templateA, analystA.userId(), start, end, List.of(employeeA, employeeB)));
        assertThrows(ResourceNotFoundException.class, () -> manager.update(campaignA, "template", templateB, analystA.userId(), start, end, List.of(employeeA)));
        assertThrows(ResourceNotFoundException.class, () -> manager.update(campaignA, "analyst", templateA, analystB.userId(), start, end, List.of(employeeA)));
        assertEquals(campaignsBefore, db.count("Campaign"));
        assertEquals(resultsBefore, db.count("CampaignResult"));
        assertEquals(originalTargets, repository.read(orgA, s -> s.results(campaignA).stream().map(OrganizationRepository.ResultView::id).toList()));
        assertEquals(3, repository.<Integer>read(orgB, s -> s.results(campaignB).size()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Svetima ir neegzistuojanti kampanija grąžina vienodą klaidą; svetimos kampanijos duomenys nekeičiami")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void foreignAndMissingCampaignsFailEquallyAndCannotMutateEitherTenant() {
        String originalB = repository.read(orgB, s -> s.campaign(campaignB).orElseThrow().getName());
        assertEquals(assertThrows(ResourceNotFoundException.class, () -> manager(managerA).delete(campaignB)).getMessage(),
                assertThrows(ResourceNotFoundException.class, () -> manager(managerA).delete(Long.MAX_VALUE)).getMessage());
        assertThrows(ResourceNotFoundException.class, () -> manager(managerA).update(campaignB, "stolen", templateA, analystA.userId(), start, end, List.of(employeeA)));
        assertThrows(ResourceNotFoundException.class, () -> analyst(analystA).start(campaignB));
        assertThrows(ResourceNotFoundException.class, () -> analyst(analystA).pause(campaignB));
        assertThrows(ResourceNotFoundException.class, () -> analyst(analystA).complete(campaignB));
        assertEquals(originalB, repository.read(orgB, s -> s.campaign(campaignB).orElseThrow().getName()));
        assertEquals(CampaignStatus.DRAFT, repository.read(orgB, s -> s.campaign(campaignB).orElseThrow().getStatus()));
        assertEquals(CampaignStatus.DRAFT, repository.read(orgA, s -> s.campaign(campaignA).orElseThrow().getStatus()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Prieš veiksmą iš naujo tikrinamas kampanijos savininkas, naudotojo vaidmuo ir paskyros aktyvumas")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void storedOwnershipRolesAndActiveStatusAreRevalidated() {
        User otherManager = work.inTransaction(em -> {
            User u = new User(em.find(Organization.class, orgA), "Other", "Manager", "other@a.invalid", "hash",
                    UserRole.CYBERSECURITY_MANAGER, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE);
            em.persist(u);
            return u;
        });
        ActorContext other = ActorContext.from(otherManager);
        assertTrue(manager(other).findAssignments("", null).isEmpty());
        assertThrows(AccessDeniedException.class, () -> manager(other).delete(campaignA));
        assertThrows(AccessDeniedException.class, () -> manager(other).update(campaignA, "stolen", templateA, analystA.userId(), start, end, List.of(employeeA)));
        User otherAnalyst = work.inTransaction(em -> {
            User u = new User(em.find(Organization.class, orgA), "Other", "Analyst", "other-analyst@a.invalid", "hash",
                    UserRole.CYBERSECURITY_ANALYST, TwoOrganizationFixture.NOW, AccountStatus.ACTIVE);
            em.persist(u);
            return u;
        });
        ActorContext unassigned = ActorContext.from(otherAnalyst);
        assertTrue(analyst(unassigned).findAssigned("", null).isEmpty());
        assertThrows(AccessDeniedException.class, () -> analyst(unassigned).start(campaignA));
        assertThrows(AccessDeniedException.class, () -> analyst(unassigned).pause(campaignA));
        assertThrows(AccessDeniedException.class, () -> analyst(unassigned).complete(campaignA));
        assertThrows(AccessDeniedException.class, () -> analyst(managerA).start(campaignA));
        work.inTransaction(em -> {
            em.find(User.class, analystA.userId()).disableAccount();
            return null;
        });
        assertThrows(AccessDeniedException.class, () -> analyst(analystA).findAssigned("", null));
        assertThrows(AccessDeniedException.class, () -> analyst(analystA).start(campaignA));
        work.inTransaction(em -> {
            em.find(User.class, managerA.userId()).setUserRole(UserRole.EMPLOYEE);
            return null;
        });
        assertThrows(AccessDeniedException.class, () -> manager(managerA).findTemplates());
    }

    private Conversation conversation(long resultId) {
        return work.inTransaction(em -> {
            CampaignResult r = em.find(CampaignResult.class, resultId);
            Conversation c = new Conversation(ConversationType.SIMULATION, r, start);
            c.addHumanMessage(r.getTargetEmployee(), "employee reply", start);
            c.addAiMessage("AI draft", start.plusSeconds(1));
            em.persist(c);
            return c;
        });
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Svetimi arba tarpusavyje nesusiję kampanijų, rezultatų, pokalbių ir žinučių ID nesuteikia prieigos")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void joinedDescendantsAndParentCombinationsStayScoped() {
        Conversation a = conversation(resultA), b = conversation(resultB);
        long messageA = a.getMessages().getFirst().getId(), messageB = b.getMessages().getFirst().getId();
        repository.read(orgA, s -> {
            assertEquals(3, s.results(campaignA).size());
            assertTrue(s.results(campaignB).isEmpty());
            assertTrue(s.result(campaignB, resultB).isEmpty());
            assertTrue(s.result(campaignA, resultB).isEmpty());
            assertTrue(s.conversation(campaignA, resultA, b.getId()).isEmpty());
            assertTrue(s.conversation(campaignB, resultB, b.getId()).isEmpty());
            assertTrue(s.message(campaignA, resultA, a.getId(), messageB).isEmpty());
            assertTrue(s.message(campaignA, resultB, a.getId(), messageA).isEmpty());
            assertEquals("employee reply", s.message(campaignA, resultA, a.getId(), messageA).orElseThrow().content());
            assertEquals(2, s.conversation(campaignA, resultA, a.getId()).orElseThrow().messages().size());
            return null;
        });
        CampaignResultsService managerResults = new CampaignResultsService(repository, managerA, clock);
        assertEquals(3, managerResults.results(campaignA).size());
        assertThrows(ResourceNotFoundException.class, () -> managerResults.results(campaignB));
        assertThrows(AccessDeniedException.class, () -> managerResults.conversations(campaignA, resultA));
        CampaignResultsService analystResults = new CampaignResultsService(repository, analystA, clock);
        assertEquals(1, analystResults.conversations(campaignA, resultA).size());
        assertThrows(ResourceNotFoundException.class, () -> analystResults.conversations(campaignA, resultB));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Rezultato užrakinimui būtina transakcija ir sava organizacija; klaidos atveju daliniai pakeitimai atšaukiami")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void scopedLocksRequireTransactionAndRollbackPartialMutation() {
        assertThrows(IllegalStateException.class, () -> repository.read(orgA, s -> s.lockResult(campaignA, resultA)));
        assertThrows(ResourceNotFoundException.class, () -> repository.inTransaction(orgA, s -> s.lockResult(campaignB, resultB)));
        assertThrows(ResourceNotFoundException.class, () -> repository.inTransaction(orgA, s -> s.lockResult(campaignA, resultB)));
        assertThrows(IllegalStateException.class, () -> repository.inTransaction(orgA, s -> {
            s.lockResult(campaignA, resultA).close(start);
            throw new IllegalStateException("rollback");
        }));
        assertEquals(SimulationState.PENDING, repository.read(orgA, s -> s.result(campaignA, resultA).orElseThrow().state()));
        repository.inTransaction(orgA, s -> {
            s.lockResult(campaignA, resultA).close(start);
            return null;
        });
        assertEquals(SimulationState.CANCELLED, repository.read(orgA, s -> s.result(campaignA, resultA).orElseThrow().state()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Savo organizacijoje kampanija sukuriama, redaguojama, paleidžiama, sustabdoma, pratęsiama ir užbaigiama; juodraštį galima ištrinti")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void sameOrganizationSetupAndAssignedLifecycleStillWork() {
        SimulationAssignmentService manager = manager(managerA);
        Campaign c = manager.create("New", templateA, analystA.userId(), start, end, List.of(employeeA));
        long target = repository.read(orgA, s -> s.results(c.getId()).getFirst().id());
        manager.update(c.getId(), "Changed", templateA, analystA.userId(), start, end, List.of(employeeA));
        assertEquals(target, repository.<Long>read(orgA, s -> s.results(c.getId()).getFirst().id()));
        assertEquals(CampaignStatus.ACTIVE, analyst(analystA).start(c.getId()).getStatus());
        assertEquals(CampaignStatus.PAUSED, analyst(analystA).pause(c.getId()).getStatus());
        assertEquals(CampaignStatus.ACTIVE, analyst(analystA).resume(c.getId()).getStatus());
        assertEquals(CampaignStatus.COMPLETED, analyst(analystA).complete(c.getId()).getStatus());
        Campaign draft = manager.create("Delete", templateA, analystA.userId(), start, end, List.of(employeeA));
        manager.delete(draft.getId());
        assertTrue(repository.<Boolean>read(orgA, s -> s.campaign(draft.getId()).isEmpty()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Svetimos kampanijos ataskaita neprieinama; nepavykęs publikavimas nesukuria ataskaitos ir nesugadina esamo juodraščio")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void reportsRejectForeignCampaignAndFailedPublishRollsBack() {
        Campaign a = repository.read(orgA, s -> s.campaign(campaignA).orElseThrow());
        Campaign b = repository.read(orgB, s -> s.campaign(campaignB).orElseThrow());
        CampaignResultsService serviceA = new CampaignResultsService(repository, analystA, clock);
        CampaignResultsService serviceB = new CampaignResultsService(repository, analystB, clock);
        serviceB.saveDraft(b, "B report", "B findings", "B recommendations");
        assertThrows(ResourceNotFoundException.class, () -> serviceA.report(b));
        assertThrows(ResourceNotFoundException.class, () -> serviceA.saveDraft(b, "stolen", "", ""));
        assertTrue(repository.<Boolean>read(orgA, s -> s.report(campaignB).isEmpty()));
        assertThrows(IllegalArgumentException.class, () -> serviceA.publish(a, "invalid", "", ""));
        assertTrue(serviceA.report(a).isEmpty());
        serviceA.saveDraft(a, "A report", "A findings", "A recommendations");
        assertThrows(IllegalArgumentException.class, () -> serviceA.publish(a, "invalid", "", ""));
        assertEquals("A report", serviceA.report(a).orElseThrow().getTitle());
        assertNotNull(serviceA.publish(a, "A report", "A findings", "A recommendations").getPublishedAt());
        assertEquals("B report", serviceB.report(b).orElseThrow().getTitle());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Net klaidingai duomenų bazėje susiejus svetimą darbuotoją, jo žinutės ir pokalbiai nerodomi")
    @org.junit.jupiter.api.Tag("IZOLIAVIMO")
    void scalarHistoryCannotExposeMalformedForeignAssociations() {
        Conversation a = conversation(resultA);
        long messageId = a.getMessages().getFirst().getId();
        work.inTransaction(em -> {
            em.createNativeQuery("update ChatMessage set sender_id = :foreign where id = :id")
                    .setParameter("foreign", employeeB).setParameter("id", messageId).executeUpdate();
            return null;
        });
        repository.read(orgA, s -> {
            assertTrue(s.message(campaignA, resultA, a.getId(), messageId).isEmpty());
            var history = s.conversation(campaignA, resultA, a.getId()).orElseThrow();
            assertEquals(1, history.messages().size());
            assertTrue(history.messages().getFirst().aiSender());
            assertThrows(UnsupportedOperationException.class, () -> history.messages().clear());
            return null;
        });
        work.inTransaction(em -> {
            em.createNativeQuery("update Conversation set employee_id = :foreign where id = :id")
                    .setParameter("foreign", employeeB).setParameter("id", a.getId()).executeUpdate();
            return null;
        });
        assertTrue(repository.<Boolean>read(orgA, s -> s.conversation(campaignA, resultA, a.getId()).isEmpty()));
        assertTrue(repository.<Boolean>read(orgA, s -> s.message(campaignA, resultA, a.getId(), messageId).isEmpty()));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Užrakinus rezultatą perskaitoma kitos transakcijos išsaugota naujausia kampanijos ir rezultato būsena")
    @org.junit.jupiter.api.Tag("KONFLIKTINIS")
    void lockingRefreshesStateCachedBeforeAnotherTransactionCommits() {
        repository.inTransaction(orgA, scope -> {
            Campaign cached = scope.campaign(campaignA).orElseThrow();
            assertEquals(CampaignStatus.DRAFT, cached.getStatus());
            assertEquals(SimulationState.PENDING, cached.getTargets().getFirst().getState());
            // A different unit of work commits after this EntityManager has already cached the rows.
            new JpaUnitOfWork(db.factory).inTransaction(em -> {
                Campaign changed = em.find(Campaign.class, campaignA);
                changed.start();
                changed.pause();
                em.find(CampaignResult.class, resultA).close(start);
                return null;
            });
            CampaignResult locked = scope.lockResult(campaignA, resultA);
            assertEquals(CampaignStatus.PAUSED, locked.getCampaign().getStatus());
            assertEquals(SimulationState.CANCELLED, locked.getState());
            return null;
        });
    }
}
