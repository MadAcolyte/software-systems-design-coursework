package com.dev.backend.campaign;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import com.jayway.jsonpath.JsonPath;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CampaignEndpointsTest {
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;
    MockMvc mvc;
    User manager;
    User analyst;
    String managerBearer;
    String analystBearer;

    private static final String CONFIGURATION =
            "{\"name\":\"Training\",\"templateId\":1,\"analystId\":2,\"targetIds\":[2]}";

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        Organization organization = new Organization(1L);
        entities.persist(organization);
        manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
        analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
        entities.persist(manager);
        entities.persist(analyst);
        entities.persist(new PhishingTemplate(1L, "Template", null, null, null,
                null, null, null, null, manager));
        entities.flush();
        managerBearer = "Bearer " + auth.login(manager.getEmail(), "test".toCharArray()).accessToken();
        analystBearer = "Bearer " + auth.login(analyst.getEmail(), "test".toCharArray()).accessToken();
    }

    @Test
    void createsReadsUpdatesListsAndDeletesPersistedDraft() throws Exception {
        String response = mvc.perform(post("/campaigns").header("Authorization", managerBearer)
                        .contentType("application/json").content(CONFIGURATION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.targets[0].id").value(2))
                .andExpect(jsonPath("$.createdBy.id").value(1))
                .andExpect(jsonPath("$.createdBy.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.organization").doesNotExist())
                .andExpect(jsonPath("$.targets[0].lastLoginAt").doesNotExist())
                .andExpect(jsonPath("$.targets[0].organization").doesNotExist())
                .andExpect(jsonPath("$.template.createdBy").doesNotExist())
                .andExpect(jsonPath("$.template.bodyHtml").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        Number id = JsonPath.read(response, "$.id");
        String url = "/campaigns/" + id;
        entities.flush();
        entities.clear();
        mvc.perform(get(url).header("Authorization", analystBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Training"));
        mvc.perform(put(url).header("Authorization", analystBearer)
                        .contentType("application/json").content(CONFIGURATION))
                .andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization", managerBearer).contentType("application/json")
                        .content(CONFIGURATION.replace("Training", "Updated")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Updated"));
        entities.flush();
        entities.clear();
        mvc.perform(get("/campaigns").header("Authorization", managerBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Updated"));
        mvc.perform(delete(url).header("Authorization", managerBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.intValue()));
        entities.flush();
        entities.clear();
        assertNull(entities.find(Campaign.class, id.longValue()));
        mvc.perform(get(url).header("Authorization", managerBearer)).andExpect(status().isNotFound());
    }

    @Test
    void engineerEditsOnlyThePathRowInTheirOrganization() throws Exception {
        Organization local = manager.getOrganization();
        Organization other = new Organization(30L);
        entities.persist(other);
        User engineer = user(3L, UserRole.CYBERSECURITY_ENGINEER, local);
        User foreign = user(4L, UserRole.EMPLOYEE, other);
        entities.persist(engineer);
        entities.persist(foreign);
        entities.persist(new PhishingTemplate(4L, "Foreign", null, null, null, null, null, null, null, foreign));
        String bearer = "Bearer " + auth.login(engineer.getEmail(), "test".toCharArray()).accessToken();
        String originalHash = analyst.getPasswordHash();
        mvc.perform(get("/users/directory").header("Authorization", managerBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].organization").doesNotExist());
        mvc.perform(get("/users").header("Authorization", managerBearer)).andExpect(status().isForbidden());
        mvc.perform(get("/templates").header("Authorization", managerBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        for (String url : List.of("/templates/4", "/users/4", "/templates/99", "/users/99")) {
            mvc.perform(get(url).header("Authorization", bearer)).andExpect(status().isNotFound());
            mvc.perform(put(url).header("Authorization", bearer).contentType("application/json").content("{}"))
                    .andExpect(status().isNotFound());
            mvc.perform(delete(url).header("Authorization", bearer)).andExpect(status().isNotFound());
        }
        mvc.perform(put("/users/2").header("Authorization", bearer).contentType("application/json")
                        .content("""
                                {"id":4,"name":"Edited","surname":"Surname","email":"updated@example.com",
                                 "passwordHash":"changed","organization":{"id":30}}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(2))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(put("/templates/1").header("Authorization", bearer).contentType("application/json")
                        .content("""
                                {"id":4,"name":"Edited","createdBy":{"id":4}}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(1));
        entities.flush();
        entities.clear();
        User edited = entities.find(User.class, 2L);
        assertEquals("Edited", edited.getName());
        assertEquals(originalHash, edited.getPasswordHash());
        assertEquals(UserRole.CYBERSECURITY_ANALYST, edited.getRole());
        assertEquals(1L, edited.requireOrganizationId());
        assertEquals("Name", entities.find(User.class, 4L).getName());
        assertEquals(1L, entities.find(PhishingTemplate.class, 1L).getCreatedBy().getId());
        assertEquals("Foreign", entities.find(PhishingTemplate.class, 4L).getName());
    }

    @Test
    void completedCampaignAndResultRemainAvailable() throws Exception {
        Campaign campaign = new Campaign("Evidence", entities.find(PhishingTemplate.class, 1L),
                manager, analyst, List.of(analyst));
        entities.persist(campaign);
        CampaignResult result = new CampaignResult(campaign, analyst);
        entities.persist(result);
        campaign.start(analyst);
        campaign.complete(analyst);
        entities.flush();
        entities.clear();
        mvc.perform(delete("/campaigns/" + campaign.getId()).header("Authorization", managerBearer))
                .andExpect(status().isConflict());
        entities.clear();
        assertEquals(CampaignStatus.COMPLETED, entities.find(Campaign.class, campaign.getId()).getStatus());
        assertNotNull(entities.find(CampaignResult.class, result.getId()));
    }

    @Test
    void managerAndAssignedAnalystReadStatisticsAndOthersCannot() throws Exception {
        Campaign campaign = new Campaign("Statistics", entities.find(PhishingTemplate.class, 1L),
                manager, analyst, List.of(analyst));
        entities.persist(campaign);
        User colleague = user(5L, UserRole.CYBERSECURITY_ANALYST, campaign.getOrganization());
        entities.persist(colleague);
        entities.flush();
        String colleagueBearer = "Bearer " + auth.login(colleague.getEmail(), "test".toCharArray()).accessToken();
        String url = "/campaigns/" + campaign.getId() + "/summary";

        mvc.perform(get(url).header("Authorization", managerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targeted").value(1))
                .andExpect(jsonPath("$.outcomes.UNDETERMINED").value(1))
                .andExpect(jsonPath("$.outcomes.FAILED").value(0))
                .andExpect(jsonPath("$.deliveries.SENT").value(0))
                .andExpect(jsonPath("$.participants[0].email").value(analyst.getEmail()))
                .andExpect(jsonPath("$.participants[0].state").value("PENDING"))
                .andExpect(jsonPath("$.participants[0].passwordHash").doesNotExist());
        mvc.perform(get(url).header("Authorization", analystBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targeted").value(1));
        mvc.perform(get(url).header("Authorization", colleagueBearer)).andExpect(status().isForbidden());
        mvc.perform(get("/campaigns/999999/summary").header("Authorization", managerBearer))
                .andExpect(status().isNotFound());
    }

    @Test
    void legacyDraftWithForeignTargetCanBeRepairedWithoutDisclosingTheTarget() throws Exception {
        Organization foreign = new Organization(99L);
        entities.persist(foreign);
        entities.persist(user(99L, UserRole.EMPLOYEE, foreign));
        Campaign campaign = new Campaign("Legacy", entities.find(PhishingTemplate.class, 1L),
                manager, analyst, List.of(analyst));
        entities.persist(campaign);
        entities.flush();
        entities.createNativeQuery("update campaign_targets set user_id = 99 where campaign_id = :id")
                .setParameter("id", campaign.getId()).executeUpdate();
        entities.clear();
        String url = "/campaigns/" + campaign.getId();
        mvc.perform(get(url).header("Authorization", managerBearer)).andExpect(status().isConflict());
        mvc.perform(get("/campaigns").header("Authorization", managerBearer)).andExpect(status().isConflict());
        mvc.perform(put(url).header("Authorization", managerBearer).contentType("application/json").content(CONFIGURATION))
                .andExpect(status().isOk()).andExpect(jsonPath("$.targets[0].id").value(2));
        entities.flush();
        entities.clear();
        mvc.perform(get(url).header("Authorization", managerBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.targets.length()").value(1));
    }

    @Test
    void creationUsesAuthenticatedOrganizationServerAssignedIdsAndRejectsOtherRoles() throws Exception {
        User engineer = user(3L, UserRole.CYBERSECURITY_ENGINEER, manager.getOrganization());
        entities.persist(engineer);
        String bearer = "Bearer " + auth.login(engineer.getEmail(), "test".toCharArray()).accessToken();
        // The client no longer supplies an id; the server assigns it and forces its own organization.
        String userBody = """
                {"name":"New","surname":"User","email":"new.user@example.com","password":"test-pass",
                 "role":"CYBERSECURITY_MANAGER","organization":{"id":888}}
                """;
        mvc.perform(post("/users").header("Authorization", bearer).contentType("application/json").content(userBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.organization.id").value(1))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        String templateBody = """
                {"name":"T","subject":"S","bodyHtml":"<p>hi</p>","difficulty":"EASY"}
                """;
        mvc.perform(post("/templates").header("Authorization", bearer).contentType("application/json").content(templateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.createdById").value(3));
        // Non-engineers may not create users or templates.
        mvc.perform(post("/users").header("Authorization", managerBearer).contentType("application/json").content(userBody))
                .andExpect(status().isForbidden());
        mvc.perform(post("/templates").header("Authorization", managerBearer).contentType("application/json").content(templateBody))
                .andExpect(status().isForbidden());
    }

    @Test
    void legacyManagerWithoutOrganizationCannotListOrCreate() throws Exception {
        User orphan = user(9L, UserRole.CYBERSECURITY_MANAGER, null);
        entities.persist(orphan);
        String bearer = "Bearer " + auth.login(orphan.getEmail(), "test".toCharArray()).accessToken();
        for (String url : List.of("/campaigns", "/templates", "/users/directory")) {
            mvc.perform(get(url).header("Authorization", bearer)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/campaigns").header("Authorization", bearer).contentType("application/json")
                        .content(CONFIGURATION)).andExpect(status().isForbidden());
        assertEquals(0L, entities.createQuery("select count(c) from Campaign c", Long.class).getSingleResult());
    }

    @Test
    void assignedAnalystCanReadButOtherAnalystsAndEmployeesCannot() throws Exception {
        Organization organization = manager.getOrganization();
        Campaign draft = new Campaign("Draft", entities.find(PhishingTemplate.class, 1L),
                manager, analyst, List.of());
        entities.persist(draft);
        String url = "/campaigns/" + draft.getId();
        User colleague = user(5L, UserRole.CYBERSECURITY_ANALYST, organization);
        User employee = user(6L, UserRole.EMPLOYEE, organization);
        entities.persist(colleague);
        entities.persist(employee);
        String colleagueBearer = "Bearer " + auth.login(colleague.getEmail(), "test".toCharArray()).accessToken();
        String employeeBearer = "Bearer " + auth.login(employee.getEmail(), "test".toCharArray()).accessToken();
        mvc.perform(get(url).header("Authorization", analystBearer)).andExpect(status().isOk());
        mvc.perform(get("/campaigns").header("Authorization", colleagueBearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(url).header("Authorization", colleagueBearer)).andExpect(status().isForbidden());
        mvc.perform(get("/campaigns").header("Authorization", employeeBearer)).andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization", employeeBearer)).andExpect(status().isForbidden());
    }

    private User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "user" + id + "@example.com",
                new PasswordHasher().hash("test".toCharArray()), null, null, role, organization);
    }
}

