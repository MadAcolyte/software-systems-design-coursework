package com.dev.backend.template;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.campaign.Campaign;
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

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Templates used by a campaign used to fail with HTTP 500 on delete; they are now archived instead. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TemplateArchiveTest {
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    MockMvc mvc;
    String engineerBearer;
    String managerBearer;
    Campaign campaign;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        Organization organization = new Organization(1L);
        entities.persist(organization);
        User engineer = persist(user(1L, UserRole.CYBERSECURITY_ENGINEER, organization));
        User manager = persist(user(2L, UserRole.CYBERSECURITY_MANAGER, organization));
        User analyst = persist(user(3L, UserRole.CYBERSECURITY_ANALYST, organization));
        User target = persist(user(4L, UserRole.EMPLOYEE, organization));
        PhishingTemplate used = new PhishingTemplate(1L, "Used", null, null, null, null, null, null, null, manager);
        entities.persist(used);
        entities.persist(new PhishingTemplate(2L, "Spare", null, null, null, null, null, null, null, manager));
        campaign = new Campaign("Campaign", used, manager, analyst, List.of(target));
        entities.persist(campaign);
        entities.flush();
        engineerBearer = bearerFor(engineer);
        managerBearer = bearerFor(manager);
    }

    @Test
    void templateUsedByACampaignIsArchivedAndTheCampaignKeepsIt() throws Exception {
        mvc.perform(delete("/templates/1").header("Authorization", engineerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        entities.flush();
        entities.clear();

        PhishingTemplate stored = entities.find(PhishingTemplate.class, 1L);
        assertNotNull(stored, "The row stays, so the campaign still refers to it");
        assertTrue(stored.isArchived());
        assertEquals(1L, entities.find(Campaign.class, campaign.getId()).getTemplate().getId());

        mvc.perform(get("/templates").header("Authorization", engineerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Spare"));
        mvc.perform(get("/templates/1").header("Authorization", engineerBearer)).andExpect(status().isNotFound());
        mvc.perform(put("/templates/1").header("Authorization", engineerBearer).contentType("application/json")
                        .content("{\"name\":\"Edited\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/campaigns/" + campaign.getId()).header("Authorization", managerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.template.id").value(1));
    }

    @Test
    void archivedTemplateCannotBeUsedForANewCampaign() throws Exception {
        mvc.perform(delete("/templates/1").header("Authorization", engineerBearer)).andExpect(status().isOk());
        entities.flush();

        mvc.perform(post("/campaigns").header("Authorization", managerBearer).contentType("application/json")
                        .content("{\"name\":\"Next\",\"templateId\":1,\"analystId\":3,\"targetIds\":[4]}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/campaigns").header("Authorization", managerBearer).contentType("application/json")
                        .content("{\"name\":\"Next\",\"templateId\":2,\"analystId\":3,\"targetIds\":[4]}"))
                .andExpect(status().isOk());
    }

    @Test
    void unusedTemplateIsArchivedTheSameWay() throws Exception {
        mvc.perform(delete("/templates/2").header("Authorization", engineerBearer)).andExpect(status().isOk());
        mvc.perform(delete("/templates/2").header("Authorization", engineerBearer)).andExpect(status().isNotFound());
        entities.flush();
        entities.clear();

        assertTrue(entities.find(PhishingTemplate.class, 2L).isArchived());
    }

    private User persist(User user) {
        entities.persist(user);
        return user;
    }

    private String bearerFor(User user) {
        return "Bearer " + auth.login(user.getEmail(), "test".toCharArray()).accessToken();
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "user" + id + "@example.com",
                new PasswordHasher().hash("test".toCharArray()), null, null, role, organization);
    }
}
