package com.dev.backend.security;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.campaign.Campaign;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Client isolation: a signed-in manager of organization 1 uses the identifier of an organization 2
 * campaign. The server takes the organization from the signed-in user, never from the request, so
 * reading and changing that campaign is refused and organization 2's data stays unchanged.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TenantIsolationTest {
    private static final String PASSWORD = "test";
    private static final String PASSWORD_HASH = new PasswordHasher().hash(PASSWORD.toCharArray());

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    @Test
    void managerCannotReadOrChangeAnotherOrganizationsCampaign() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        User ownManager = persist(user(1L, UserRole.CYBERSECURITY_MANAGER, persist(new Organization(1L))));
        Campaign foreignCampaign = foreignCampaign(persist(new Organization(2L)));
        entities.flush();
        String bearer = "Bearer " + auth.login(ownManager.getEmail(), PASSWORD.toCharArray()).accessToken();
        String path = "/campaigns/" + foreignCampaign.getId();

        int readStatus = mvc.perform(request(HttpMethod.GET, path).header("Authorization", bearer))
                .andReturn().getResponse().getStatus();
        int deleteStatus = mvc.perform(request(HttpMethod.DELETE, path).header("Authorization", bearer))
                .andReturn().getResponse().getStatus();

        assertEquals(403, readStatus);
        assertEquals(403, deleteStatus);
        entities.clear();
        Campaign stored = entities.find(Campaign.class, foreignCampaign.getId());
        assertNotNull(stored, "Organization 2 campaign must still exist");
        assertEquals("Foreign campaign", stored.getName());
    }

    private Campaign foreignCampaign(Organization foreign) {
        User engineer = persist(user(11L, UserRole.CYBERSECURITY_ENGINEER, foreign));
        User manager = persist(user(12L, UserRole.CYBERSECURITY_MANAGER, foreign));
        User analyst = persist(user(13L, UserRole.CYBERSECURITY_ANALYST, foreign));
        User employee = persist(user(14L, UserRole.EMPLOYEE, foreign));
        PhishingTemplate template = persist(new PhishingTemplate(21L, "Foreign template", null, "Subject",
                "<p>Body</p>", null, null, null, null, engineer));
        return persist(new Campaign("Foreign campaign", template, manager, analyst, List.of(employee)));
    }

    private <T> T persist(T entity) {
        entities.persist(entity);
        return entity;
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "user" + id + "@example.com",
                PASSWORD_HASH, null, Instant.now(), role, organization);
    }
}
