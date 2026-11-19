package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:campaign-races")
@ActiveProfiles("test")
class CampaignConcurrencyTest {
    @Autowired TransactionTemplate transactions;
    @Autowired EntityManager entities;
    @Autowired CampaignService service;
    @Autowired CampaignRepo campaigns;

    @Test
    void competingMutationsLeaveStateConsistentWithTheirCommitOrder() throws Exception {
        Organization organization = new Organization(1L);
        User manager = new User(1L, "Manager", null, null, null, null, null,
                UserRole.CYBERSECURITY_MANAGER, organization);
        User analyst = new User(2L, "Analyst", null, null, null, null, null,
                UserRole.CYBERSECURITY_ANALYST, organization);
        long id = transactions.execute(status -> {
            entities.persist(organization);
            entities.persist(manager);
            entities.persist(analyst);
            var template = new PhishingTemplate(1L, "Template", null, null, null, null, null, null, null, manager);
            entities.persist(template);
            var draft = new Campaign("Original", template, manager, analyst, List.of());
            entities.persist(draft);
            return draft.getId();
        });
        var edit = new CampaignConfiguration("Changed", 1L, 2L, List.of());
        boolean edited = race(() -> service.startCampaign(id, analyst), () -> service.updateCampaign(id, edit, manager));
        Campaign active = campaigns.findById(id).orElseThrow();
        assertEquals(CampaignStatus.ACTIVE, active.getStatus());
        assertEquals(edited ? "Changed" : "Original", active.getName());

        race(() -> service.completeCampaign(id, analyst), () -> service.pauseCampaign(id, analyst));
        Campaign completed = campaigns.findById(id).orElseThrow();
        assertEquals(CampaignStatus.COMPLETED, completed.getStatus());
        assertNotNull(completed.getCompletedAt());
    }

    // The first operation succeeds in either order. The second may legitimately see a state conflict.
    private boolean race(Runnable first, Runnable second) throws Exception {
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var required = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                first.run();
                return null;
            });
            var competing = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    second.run();
                    return true;
                } catch (ConflictException conflict) {
                    assertTrue(conflict.getMessage().startsWith("Operation is not allowed while campaign is "));
                    return false;
                }
            });
            required.get(15, TimeUnit.SECONDS);
            return competing.get(15, TimeUnit.SECONDS);
        }
    }
}
