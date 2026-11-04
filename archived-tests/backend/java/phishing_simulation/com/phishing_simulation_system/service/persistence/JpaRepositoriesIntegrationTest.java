package phishing_simulation.com.phishing_simulation_system.service.persistence;

import phishing_simulation.com.phishing_simulation_system.service.auth.AuthService;
import phishing_simulation.com.phishing_simulation_system.service.campaign.CampaignResultsService;
import phishing_simulation.com.phishing_simulation_system.service.feedback.CommentModerationService;
import phishing_simulation.com.phishing_simulation_system.service.training.EmployeeTrainingService;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import phishing_simulation.com.phishing_simulation_system.service.auth.SessionContext;
import phishing_simulation.com.phishing_simulation_system.service.training.TrainingManagementService;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignResult;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignReport;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignSchedule;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Rating;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.SimulationLog;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Comment;
import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ConversationType;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginResult;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaCampaignRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaEntityStore;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaLoginAttemptRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaPhishingTemplateRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaRatingRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaTrainingRatingRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaApplicationPersistence;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUserRepository;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ModerationStatus;
import phishing_simulation.com.phishing_simulation_system.domain.training.Training;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingRating;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JpaRepositoriesIntegrationTest {
    @Test
    @EnabledIfSystemProperty(named = "mysql.it", matches = "true")
    void savesAndReloadsRelatedEntitiesAndUpdatesUserEmail() {
        var settings = new phishing_simulation.com.phishing_simulation_system.backend.persistence.MvpDatabaseSettings(
                System.getProperty("mysql.test.url"), System.getProperty("mysql.test.user"), System.getProperty("mysql.test.password"));
        settings.requireTestSchema();
        try (EntityManagerFactory factory = phishing_simulation.com.phishing_simulation_system.backend.persistence.MvpPersistence.open(settings)) {
            exercise(factory);
        }
    }

    @Test
    void existingPersistenceAndServiceRulesWorkThroughPortsOnH2() {
        try (var database = new phishing_simulation.com.phishing_simulation_system.support.JpaTestDatabase()) {
            exercise(database.factory());
        }
    }

    private static void exercise(EntityManagerFactory factory) {
        JpaUnitOfWork work = new JpaUnitOfWork(factory);
        JpaUserRepository users = new JpaUserRepository(work);
        JpaPhishingTemplateRepository templates = new JpaPhishingTemplateRepository(work);
        JpaCampaignRepository campaigns = new JpaCampaignRepository(work);
        JpaRatingRepository ratings = new JpaRatingRepository(work);
        JpaTrainingRatingRepository trainingRatings = new JpaTrainingRatingRepository(work);
        JpaEntityStore<Training> trainings = new JpaEntityStore<>(work, Training.class);
        JpaEntityStore<TrainingAssignment> assignments = new JpaEntityStore<>(work, TrainingAssignment.class);
        Instant created = Instant.parse("2026-01-01T12:00:00Z");
        User manager = user("Manager", "manager", UserRole.CYBERSECURITY_MANAGER, created);
        User analyst = user("Analyst", "analyst", UserRole.CYBERSECURITY_ANALYST, created);
        User employee = user("Employee", "employee", UserRole.EMPLOYEE, created);
        User engineer = user("Engineer", "engineer", UserRole.CYBERSECURITY_ENGINEER, created);
        var organization = new phishing_simulation.com.phishing_simulation_system.domain.identity.Organization("test", "Test");
        work.inTransaction(em -> { em.persist(organization); return null; });
        for (User user : java.util.List.of(manager, analyst, employee, engineer)) user.assignOrganization(organization);
        users.save(manager);
        users.save(analyst);
        users.save(employee);
        users.save(engineer);
        CommentModerationService moderation = new CommentModerationService(new JpaApplicationPersistence(work), engineer);
        JpaLoginAttemptRepository attempts = new JpaLoginAttemptRepository(work);
        AuthService authentication = new AuthService(users, attempts, new PasswordHasher(),
                new SessionContext(), Clock.fixed(created.plusSeconds(5), ZoneOffset.UTC));
        assertEquals(LoginResult.SUCCESS,
                authentication.login("manager@example.invalid", "test-password".toCharArray()));
        assertTrue(authentication.currentUser().isPresent());

        PhishingTemplate template = new PhishingTemplate("Awareness", "Review this",
                "<p>Training message</p>", null, 1, manager);
        templates.save(template);
        Campaign campaign = new Campaign("January exercise", template, manager, analyst,
                new CampaignSchedule(created.plusSeconds(60), created.plusSeconds(3600)), created);
        campaign.addTarget(employee, created.plusSeconds(60));
        campaigns.save(campaign);

        assertNotNull(campaign.getId());
        assertEquals(1, campaigns.findAll().size());
        assertEquals(1, campaigns.findAll().getFirst().getTargets().size());
        assertEquals("Awareness", campaigns.findAll().getFirst().getTemplate().getTitle());

        CampaignResultsService analystResults = new CampaignResultsService(campaigns, new JpaApplicationPersistence(work), analyst,
                Clock.fixed(created.plusSeconds(80), ZoneOffset.UTC));
        CampaignResultsService managerResults = new CampaignResultsService(campaigns, new JpaApplicationPersistence(work), manager,
                Clock.fixed(created.plusSeconds(80), ZoneOffset.UTC));
        assertEquals(1, analystResults.results(campaign).size());
        assertEquals(1, managerResults.results(campaign).size());
        CampaignReport draft = analystResults.saveDraft(campaign, "January report", "Observed a report", "Continue training");
        assertNotNull(draft.getId());
        assertEquals("January report", analystResults.report(campaign).orElseThrow().getTitle());
        CampaignReport published = analystResults.publish(campaign, "Final report", "Observed a report", "Continue training");
        assertNotNull(published.getPublishedAt());
        assertThrows(IllegalStateException.class,
                () -> analystResults.saveDraft(campaign, "Changed", "Text", "Text"));

        campaign.start();
        CampaignResult simulation = campaign.getTargets().getFirst();
        simulation.markSent(created.plusSeconds(60));
        simulation.recordReported(created.plusSeconds(61));
        campaigns.save(campaign);
        Rating templateRating = new Rating(employee, simulation, 5, "Useful", created.plusSeconds(62));
        ratings.save(templateRating);
        assertEquals(1, ratings.findByTemplate(template).size());

        SimulationLog log = new SimulationLog(simulation, analyst);
        log.updateDescription("Reported the message", 0);
        new JpaEntityStore<>(work, SimulationLog.class).save(log);
        assertNotNull(log.getId());

        Training training = new Training("Follow-up", null, "Read and practice", null,
                analyst, created.plusSeconds(63));
        trainings.save(training);
        TrainingAssignment assignment = new TrainingAssignment(training, employee, analyst,
                created.plusSeconds(63));
        assignment.acknowledgeMaterial(created.plusSeconds(64));
        assignments.save(assignment);
        Campaign assessment = new Campaign("Assessment", template, manager, analyst,
                new CampaignSchedule(created.plusSeconds(65), created.plusSeconds(3600)),
                created.plusSeconds(63));
        CampaignResult assessmentResult = assessment.addTarget(employee, created.plusSeconds(65), assignment);
        assessment.start();
        assessmentResult.markSent(created.plusSeconds(65));
        assessmentResult.recordReported(created.plusSeconds(66));
        campaigns.save(assessment);
        assignment.completeFromAssessment(assessmentResult);
        assignments.save(assignment);

        TrainingRating trainingRating = new TrainingRating(employee, assignment, 4,
                "Helpful", created.plusSeconds(67));
        trainingRatings.save(trainingRating);
        assertTrue(trainingRatings.findById(trainingRating.getId()).isPresent());
        assertEquals(1, trainingRatings.findByTraining(training).size());
        assertTrue(trainingRatings.findByAssignment(assignment).isPresent());

        TrainingManagementService trainingManagement = new TrainingManagementService(
                new JpaApplicationPersistence(work), users, campaigns, analyst, Clock.fixed(created.plusSeconds(100), ZoneOffset.UTC));
        Training workshop = trainingManagement.create("Workshop", "Hands-on practice", "Read this", null);
        trainingManagement.update(workshop, "Workshop updated", "Hands-on practice", "Read this", null);
        assertEquals(1, trainingManagement.findTrainings("updated").size());
        workshop = trainingManagement.findTrainings("updated").getFirst();
        trainingManagement.assign(workshop, List.of(employee));
        TrainingAssignment workshopAssignment = trainingManagement.findAssignments("Workshop", "Pending")
                .getFirst();
        EmployeeTrainingService employeeTraining = new EmployeeTrainingService(new JpaApplicationPersistence(work), employee,
                Clock.fixed(created.plusSeconds(101), ZoneOffset.UTC));
        employeeTraining.acknowledge(workshopAssignment);
        assertNotNull(employeeTraining.assignments().stream()
                .filter(saved -> saved.getId().equals(workshopAssignment.getId()))
                .findFirst().orElseThrow().getMaterialAcknowledgedAt());
        assertEquals(1, employeeTraining.completed().size());
        assertEquals(4, employeeTraining.rating(assignment).orElseThrow().getScore());
        employeeTraining.saveRating(assignment, 5, "Even better");
        assertEquals(5, employeeTraining.rating(assignment).orElseThrow().getScore());
        employeeTraining.deleteRating(assignment);
        assertTrue(employeeTraining.rating(assignment).isEmpty());
        employeeTraining.sendMessage(assignment, "Can I review this again?");
        assertEquals("Can I review this again?", employeeTraining.messages(assignment).getFirst().getContent());
        trainingManagement.deleteAssignment(workshopAssignment);
        assertTrue(trainingManagement.findAssignments("Workshop", "Pending").isEmpty());
        trainingManagement.archive(workshop);
        assertTrue(trainingManagement.findTrainings("Workshop").isEmpty());

        Conversation conversation = new Conversation(ConversationType.SIMULATION, simulation,
                created.plusSeconds(62));
        conversation.addHumanMessage(employee, "Is this real?", created.plusSeconds(63));
        conversation.addAiMessage("Please check the link.", created.plusSeconds(64));
        new JpaEntityStore<>(work, Conversation.class).save(conversation);
        assertNotNull(conversation.getMessages().getFirst().getId());

        Comment comment = new Comment(employee, template, "Interesting", created.plusSeconds(68));
        comment.addReply(new Comment(analyst, template, "Thanks", created.plusSeconds(69)));
        new JpaEntityStore<>(work, Comment.class).save(comment);
        assertNotNull(comment.getReplies().getFirst().getId());
        moderation.approve(comment);
        assertEquals(ModerationStatus.APPROVED, moderation.find("Interesting", null).getFirst().getModerationStatus());
        moderation.redact(comment);
        Comment redacted = moderation.find("[deleted]", ModerationStatus.HIDDEN).getFirst();
        assertEquals(1, redacted.getReplies().size());

        attempts.save(new LoginAttempt(employee, created.plusSeconds(70), LoginResult.SUCCESS, null, null));
        assertEquals(2, attempts.findAll().size());

        manager.updateDetails("Manager", "Example", "manager-new@example.invalid", null,
                UserRole.CYBERSECURITY_MANAGER, AccountStatus.ACTIVE);
        users.update("manager@example.invalid", manager);
        assertTrue(users.findByEmail("manager-new@example.invalid").isPresent());
        assertTrue(users.findByEmail("manager@example.invalid").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> users.delete(manager));
    }


    private static User user(String name, String emailPrefix, UserRole role, Instant created) {
        User user = new User(name, "Example", emailPrefix + "@example.invalid",
                new PasswordHasher().hash("test-password".toCharArray()), role, created, AccountStatus.ACTIVE);
        user.verifyEmail(created);
        return user;
    }

}
