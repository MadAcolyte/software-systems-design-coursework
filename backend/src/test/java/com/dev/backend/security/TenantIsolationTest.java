package com.dev.backend.security;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.training.Training;
import com.dev.backend.training.TrainingAssignment;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * SaaS client isolation: a signed-in user of organization 1 puts an organization 2 identifier into
 * the request. The server takes the organization from the signed-in user, never from the request,
 * so every such read or change is refused (403 or 404) and organization 2's data stays unchanged.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TenantIsolationTest {
    private static final String PASSWORD_HASH = new PasswordHasher().hash("test".toCharArray());

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    private MockMvc mvc;
    private User ownEngineer;
    private User ownManager;
    private User ownAnalyst;
    private User ownEmployee;

    private User foreignEmployee;
    private PhishingTemplate foreignTemplate;
    private Campaign foreignCampaign;
    private Training foreignTraining;
    private TrainingAssignment foreignAssignment;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();

        Organization own = persist(new Organization(1L));
        ownEngineer = persist(user(1L, UserRole.CYBERSECURITY_ENGINEER, own));
        ownManager = persist(user(2L, UserRole.CYBERSECURITY_MANAGER, own));
        ownAnalyst = persist(user(3L, UserRole.CYBERSECURITY_ANALYST, own));
        ownEmployee = persist(user(4L, UserRole.EMPLOYEE, own));

        Organization foreign = persist(new Organization(2L));
        User foreignEngineer = persist(user(11L, UserRole.CYBERSECURITY_ENGINEER, foreign));
        User foreignManager = persist(user(12L, UserRole.CYBERSECURITY_MANAGER, foreign));
        User foreignAnalyst = persist(user(13L, UserRole.CYBERSECURITY_ANALYST, foreign));
        foreignEmployee = persist(user(14L, UserRole.EMPLOYEE, foreign));
        foreignTemplate = persist(new PhishingTemplate(21L, "Foreign template", null, "Subject", "<p>Body</p>",
                null, null, null, null, foreignEngineer));
        foreignCampaign = persist(new Campaign("Foreign campaign", foreignTemplate, foreignManager,
                foreignAnalyst, List.of(foreignEmployee)));
        foreignTraining = persist(new Training("Foreign training", "Description", "Content", null,
                foreignAnalyst, Instant.now()));
        foreignAssignment = persist(new TrainingAssignment(foreignTraining, foreignEmployee, foreignAnalyst,
                Instant.now()));
        entities.flush();
    }

    @Test
    void engineerCannotReadOrChangeAnotherOrganizationsUsersAndTemplates() throws Exception {
        String bearer = bearerFor(ownEngineer);
        Long userId = foreignEmployee.getId();
        Long templateId = foreignTemplate.getId();

        assertRefused(bearer, HttpMethod.GET, "/users/" + userId, "");
        assertRefused(bearer, HttpMethod.PUT, "/users/" + userId,
                "{\"name\":\"Changed\",\"surname\":\"Changed\",\"email\":\"changed@example.com\",\"role\":\"EMPLOYEE\"}");
        assertRefused(bearer, HttpMethod.DELETE, "/users/" + userId, "");
        assertRefused(bearer, HttpMethod.GET, "/templates/" + templateId, "");
        assertRefused(bearer, HttpMethod.PUT, "/templates/" + templateId,
                "{\"name\":\"Changed\",\"subject\":\"Changed\",\"bodyHtml\":\"<p>x</p>\",\"difficulty\":\"EASY\"}");
        assertRefused(bearer, HttpMethod.DELETE, "/templates/" + templateId, "");

        entities.clear();
        User storedUser = entities.find(User.class, userId);
        assertTrue(storedUser.isActive());
        assertEquals("Name", storedUser.getName());
        PhishingTemplate storedTemplate = entities.find(PhishingTemplate.class, templateId);
        assertFalse(storedTemplate.isArchived());
        assertEquals("Foreign template", storedTemplate.getName());
    }

    @Test
    void managerAndAnalystCannotReachAnotherOrganizationsCampaign() throws Exception {
        Long campaignId = foreignCampaign.getId();
        String managerBearer = bearerFor(ownManager);
        String analystBearer = bearerFor(ownAnalyst);

        assertRefused(managerBearer, HttpMethod.GET, "/campaigns/" + campaignId, "");
        assertRefused(managerBearer, HttpMethod.GET, "/campaigns/" + campaignId + "/summary", "");
        assertRefused(managerBearer, HttpMethod.PUT, "/campaigns/" + campaignId,
                "{\"name\":\"Changed\",\"templateId\":" + foreignTemplate.getId()
                        + ",\"analystId\":3,\"targetIds\":[4]}");
        assertRefused(managerBearer, HttpMethod.DELETE, "/campaigns/" + campaignId, "");
        assertRefused(analystBearer, HttpMethod.GET, "/campaigns/" + campaignId, "");
        assertRefused(analystBearer, HttpMethod.POST, "/campaigns/" + campaignId + "/start", "");
        assertRefused(analystBearer, HttpMethod.GET, "/campaigns/" + campaignId + "/deliveries", "");

        entities.clear();
        Campaign stored = entities.find(Campaign.class, campaignId);
        assertNotNull(stored);
        assertEquals("Foreign campaign", stored.getName());
        assertEquals(foreignCampaign.getStatus(), stored.getStatus());
    }

    @Test
    void listsContainOnlyTheSignedInUsersOrganization() throws Exception {
        String engineerUsers = body(bearerFor(ownEngineer), "/users");
        String managerCampaigns = body(bearerFor(ownManager), "/campaigns");

        assertFalse(engineerUsers.contains(foreignEmployee.getEmail()));
        assertFalse(managerCampaigns.contains("Foreign campaign"));
    }

    @Test
    void analystAndEmployeeCannotReachAnotherOrganizationsTrainings() throws Exception {
        Long trainingId = foreignTraining.getId();
        String analystBearer = bearerFor(ownAnalyst);
        String employeeBearer = bearerFor(ownEmployee);

        assertRefused(analystBearer, HttpMethod.GET, "/api/analyst/trainings/" + trainingId, "");
        assertRefused(analystBearer, HttpMethod.PUT, "/api/analyst/trainings/" + trainingId,
                "{\"title\":\"Changed\",\"description\":\"d\",\"learningContent\":\"c\"}");
        assertRefused(analystBearer, HttpMethod.DELETE, "/api/analyst/trainings/" + trainingId, "");
        assertRefused(analystBearer, HttpMethod.POST, "/api/analyst/trainings/" + trainingId + "/assignments",
                "{\"employeeIds\":[4]}");
        assertRefused(employeeBearer, HttpMethod.GET,
                "/api/employee/training-assignments/" + foreignAssignment.getId(), "");
        assertRefused(employeeBearer, HttpMethod.POST,
                "/api/employee/training-assignments/" + foreignAssignment.getId() + "/acknowledge", "");

        entities.clear();
        assertEquals("Foreign training", entities.find(Training.class, trainingId).getTitle());
    }

    private void assertRefused(String bearer, HttpMethod method, String path, String json) throws Exception {
        int status = mvc.perform(request(method, path).header("Authorization", bearer)
                        .contentType("application/json").content(json.isEmpty() ? "{}" : json))
                .andReturn().getResponse().getStatus();
        boolean refused = status == 403 || status == 404;
        assertTrue(refused, method + " " + path + " must be refused, but answered " + status);
    }

    private String body(String bearer, String path) throws Exception {
        return mvc.perform(request(HttpMethod.GET, path).header("Authorization", bearer))
                .andReturn().getResponse().getContentAsString();
    }

    private <T> T persist(T entity) {
        entities.persist(entity);
        return entity;
    }

    private String bearerFor(User user) {
        return "Bearer " + auth.login(user.getEmail(), "test".toCharArray()).accessToken();
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "user" + id + "@example.com",
                PASSWORD_HASH, null, Instant.now(), role, organization);
    }
}
