package com.dev.backend.user;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Users with campaign history used to fail with HTTP 500 on delete; they are now deactivated instead. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class UserDeactivationTest {
    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    MockMvc mvc;
    User engineer;
    User manager;
    User analyst;
    User target;
    String engineerBearer;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        Organization organization = new Organization(1L);
        entities.persist(organization);
        engineer = persist(user(1L, UserRole.CYBERSECURITY_ENGINEER, organization));
        manager = persist(user(2L, UserRole.CYBERSECURITY_MANAGER, organization));
        analyst = persist(user(3L, UserRole.CYBERSECURITY_ANALYST, organization));
        target = persist(user(4L, UserRole.EMPLOYEE, organization));
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, null, null,
                null, null, null, null, manager);
        entities.persist(template);
        entities.persist(new Campaign("Campaign", template, manager, analyst, List.of(target)));
        entities.flush();
        engineerBearer = bearerFor(engineer);
    }

    @Test
    void userWithCampaignHistoryIsDeactivatedAndHistoryIsKept() throws Exception {
        mvc.perform(delete("/users/4").header("Authorization", engineerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(4));
        entities.flush();
        entities.clear();

        User stored = entities.find(User.class, 4L);
        assertNotNull(stored, "The row stays, so campaigns still refer to it");
        assertFalse(stored.isActive());
        Long campaignsWithTarget = entities.createQuery(
                        "select count(c) from Campaign c join c.targets t where t.id = 4", Long.class)
                .getSingleResult();
        assertEquals(1L, campaignsWithTarget);

        mvc.perform(get("/users").header("Authorization", engineerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/users/4").header("Authorization", engineerBearer)).andExpect(status().isNotFound());
        mvc.perform(delete("/users/4").header("Authorization", engineerBearer)).andExpect(status().isNotFound());
    }

    @Test
    void deactivatedUserCannotSignInAndLosesAnOpenSession() throws Exception {
        String managerBearer = bearerFor(manager);
        mvc.perform(delete("/users/2").header("Authorization", engineerBearer)).andExpect(status().isOk());
        entities.flush();

        mvc.perform(get("/auth/me").header("Authorization", managerBearer)).andExpect(status().isUnauthorized());
        ResponseStatusException refused = assertThrows(ResponseStatusException.class,
                () -> auth.login(manager.getEmail(), "test".toCharArray()));
        assertEquals(HttpStatus.UNAUTHORIZED, refused.getStatusCode());
        assertEquals("Invalid email or password", refused.getReason(),
                "Same answer as a wrong password, so deactivation is not revealed");
    }

    @Test
    void deactivatedUserCannotBeAddedToACampaign() throws Exception {
        String managerBearer = bearerFor(manager);
        mvc.perform(delete("/users/4").header("Authorization", engineerBearer)).andExpect(status().isOk());
        entities.flush();

        mvc.perform(post("/campaigns").header("Authorization", managerBearer).contentType("application/json")
                        .content("{\"name\":\"Next\",\"templateId\":1,\"analystId\":3,\"targetIds\":[4]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/users/directory").header("Authorization", managerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void lastActiveEngineerCannotBeDeactivated() throws Exception {
        mvc.perform(delete("/users/1").header("Authorization", engineerBearer)).andExpect(status().isBadRequest());
        entities.flush();
        entities.clear();

        assertTrue(entities.find(User.class, 1L).isActive());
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
