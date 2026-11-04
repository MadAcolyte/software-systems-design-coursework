package phishing_simulation.com.phishing_simulation_system.service.template;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaPhishingTemplateRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUserRepository;
import phishing_simulation.com.phishing_simulation_system.support.JpaTestDatabase;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemplateServiceTest {
    private final JpaTestDatabase database = new JpaTestDatabase();
    private final JpaUserRepository users = new JpaUserRepository(database.work());
    private final TemplateService service = new TemplateService(new JpaPhishingTemplateRepository(database.work()));

    @AfterEach
    void closeDatabase() {
        database.close();
    }

    private User manager() {
        User manager = new User("Security", "Manager", "manager@example.com", "encoded-password",
                UserRole.CYBERSECURITY_MANAGER, Instant.EPOCH, AccountStatus.ACTIVE);
        manager.assignOrganization(database.organization());
        users.save(manager);
        return manager;
    }

    @Test
    void createsTemplateFromEditorInput() {
        User manager = manager();
        TemplateInput input = new TemplateInput(
                "Account alert", "Review your account", "<p>Review now</p>",
                "https://training.example.invalid/login", 3);

        PhishingTemplate created = service.create(input, manager);

        assertEquals("Account alert", created.getTitle());
        assertEquals(3, created.getComplexityLevel());
        assertEquals("https://training.example.invalid/login", created.getFakeLandingPageUrl());
        assertEquals(manager.getId(), created.getManager().getId());
        assertEquals(1, service.findAll().size());
        assertEquals(created.getId(), service.findAll().getFirst().getId());
    }

    @Test
    void updatesAndDeletesStoredTemplate() {
        User manager = manager();
        PhishingTemplate template = service.create(new TemplateInput(
                "Account alert", "Review your account", "<p>Review now</p>", null, 2), manager);

        PhishingTemplate updated = service.update(template, new TemplateInput(
                "Updated alert", "Updated subject", "<p>Updated</p>",
                "https://training.example.invalid/updated", 5));

        assertEquals(template.getId(), updated.getId());
        assertEquals("Updated alert", service.findAll().getFirst().getTitle());
        assertEquals("Updated subject", service.findAll().getFirst().getSubjectLine());
        assertEquals(5, service.findAll().getFirst().getComplexityLevel());
        assertEquals(manager.getId(), updated.getManager().getId());

        assertTrue(service.delete(template));
        assertTrue(service.findAll().isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> service.update(template, TemplateInput.blank()));
    }

    @Test
    void invalidUpdateDoesNotPartiallyChangeTemplate() {
        User manager = manager();
        PhishingTemplate template = service.create(new TemplateInput(
                "Original", "Original subject", "<p>Original</p>", null, 2), manager);

        assertThrows(IllegalArgumentException.class, () -> service.update(template,
                new TemplateInput("Changed", "Changed subject", "<p>Changed</p>", null, 0)));

        PhishingTemplate persisted = service.findAll().getFirst();
        assertEquals("Original", persisted.getTitle());
        assertEquals("Original subject", persisted.getSubjectLine());
        assertEquals(2, persisted.getComplexityLevel());
    }
}
