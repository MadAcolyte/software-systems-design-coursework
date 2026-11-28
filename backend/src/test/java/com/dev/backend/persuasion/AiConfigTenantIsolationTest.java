package com.dev.backend.persuasion;

import com.dev.backend.ai.GeminiProperties;
import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each organization's AI settings are visible to and changeable by that organization only. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AiConfigTenantIsolationTest {
    private static final long ORGANIZATION_A = 1L;
    private static final long ORGANIZATION_B = 2L;

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;
    @Autowired AiSettingsService aiSettings;
    @Autowired GeminiProperties gemini;
    @Autowired PersuasionProperties persuasion;

    MockMvc mvc;
    String engineerA;
    String engineerB;
    String managerA;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        Organization organizationA = new Organization(ORGANIZATION_A);
        Organization organizationB = new Organization(ORGANIZATION_B);
        entities.persist(organizationA);
        entities.persist(organizationB);
        engineerA = bearerFor(user(1L, UserRole.CYBERSECURITY_ENGINEER, organizationA));
        engineerB = bearerFor(user(2L, UserRole.CYBERSECURITY_ENGINEER, organizationB));
        managerA = bearerFor(user(3L, UserRole.CYBERSECURITY_MANAGER, organizationA));
    }

    @Test
    void changeBySecondOrganizationDoesNotReachTheFirst() throws Exception {
        saveSettings(engineerA, "gemini-org-a", 5, 2);

        mvc.perform(get("/config/ai").header("Authorization", engineerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geminiModel").value(gemini.getModel()))
                .andExpect(jsonPath("$.maxReplies").value(persuasion.getMaxReplies()));

        // A forged organization in the body is ignored: the organization comes from the signed-in engineer.
        mvc.perform(put("/config/ai").header("Authorization", engineerB).contentType("application/json")
                        .content("""
                                {"geminiModel":"gemini-org-b","maxReplies":1,"maxGenerationAttempts":1,
                                 "organization":{"id":1}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geminiModel").value("gemini-org-b"));
        entities.flush();
        entities.clear();

        mvc.perform(get("/config/ai").header("Authorization", engineerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geminiModel").value("gemini-org-a"))
                .andExpect(jsonPath("$.maxReplies").value(5))
                .andExpect(jsonPath("$.maxGenerationAttempts").value(2));
        assertEquals(new AiSettings("gemini-org-a", 5, 2), aiSettings.settingsFor(ORGANIZATION_A));
        assertEquals(new AiSettings("gemini-org-b", 1, 1), aiSettings.settingsFor(ORGANIZATION_B));
    }

    @Test
    void savingAgainUpdatesTheSameOrganizationRow() throws Exception {
        saveSettings(engineerA, "gemini-first", 4, 4);
        saveSettings(engineerA, "gemini-second", 6, 3);
        entities.flush();
        entities.clear();

        assertEquals(new AiSettings("gemini-second", 6, 3), aiSettings.settingsFor(ORGANIZATION_A));
        assertEquals(1L, entities.createQuery("select count(s) from OrganizationAiSettings s", Long.class)
                .getSingleResult());
    }

    @Test
    void serverSettingsAreReadOnlyAndKeyIsNeverReturned() throws Exception {
        String baseUrl = gemini.getBaseUrl();
        mvc.perform(put("/config/ai").header("Authorization", engineerA).contentType("application/json")
                        .content("""
                                {"geminiModel":"gemini-x","maxReplies":2,"maxGenerationAttempts":2,
                                 "geminiBaseUrl":"https://attacker.example.com","pollIntervalMs":1000}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geminiBaseUrl").value(baseUrl))
                .andExpect(jsonPath("$.pollIntervalMs").value(persuasion.getPollIntervalMs()))
                .andExpect(jsonPath("$.geminiApiKey").doesNotExist());
        assertEquals(baseUrl, gemini.getBaseUrl());
    }

    @Test
    void rejectsInvalidSettingsAndOtherRoles() throws Exception {
        mvc.perform(put("/config/ai").header("Authorization", engineerA).contentType("application/json")
                        .content("{\"geminiModel\":\"../other\",\"maxReplies\":3,\"maxGenerationAttempts\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/config/ai").header("Authorization", engineerA).contentType("application/json")
                        .content("{\"geminiModel\":\"gemini\",\"maxReplies\":0,\"maxGenerationAttempts\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/config/ai").header("Authorization", managerA)).andExpect(status().isForbidden());
        mvc.perform(put("/config/ai").header("Authorization", managerA).contentType("application/json")
                        .content("{\"geminiModel\":\"gemini\",\"maxReplies\":3,\"maxGenerationAttempts\":3}"))
                .andExpect(status().isForbidden());
        assertEquals(gemini.getModel(), aiSettings.settingsFor(ORGANIZATION_A).geminiModel());
    }

    private void saveSettings(String bearer, String model, int maxReplies, int maxAttempts) throws Exception {
        mvc.perform(put("/config/ai").header("Authorization", bearer).contentType("application/json")
                        .content("""
                                {"geminiModel":"%s","maxReplies":%d,"maxGenerationAttempts":%d}
                                """.formatted(model, maxReplies, maxAttempts)))
                .andExpect(status().isOk());
    }

    private String bearerFor(User user) {
        entities.persist(user);
        entities.flush();
        return "Bearer " + auth.login(user.getEmail(), "test".toCharArray()).accessToken();
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "user" + id + "@example.com",
                new PasswordHasher().hash("test".toCharArray()), null, null, role, organization);
    }
}
