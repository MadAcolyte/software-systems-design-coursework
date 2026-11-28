package com.dev.backend.persistence;

import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.template.TemplateRequest;
import com.dev.backend.template.TemplateService;
import com.dev.backend.user.NewUser;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import com.dev.backend.user.UserRole;
import com.dev.backend.user.UserService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Not {@code @Transactional}: each creation must run in its own transaction, as two HTTP requests would.
 * Uses its own organization and removes everything it created afterwards.
 */
@SpringBootTest
@ActiveProfiles("test")
class SequenceOrAssignedIdTest {
    private static final long ORGANIZATION_ID = 900L;
    private static final long HAND_PICKED_ID = 901L;
    private static final int SIMULTANEOUS_CREATIONS = 8;

    @Autowired UserService userService;
    @Autowired TemplateService templateService;
    @Autowired UserRepo users;
    @Autowired EntityManager entities;
    @Autowired TransactionTemplate transaction;

    User engineer;

    @BeforeEach
    void createOrganizationWithHandPickedEngineer() {
        engineer = transaction.execute(status -> {
            Organization organization = new Organization(ORGANIZATION_ID);
            entities.persist(organization);
            User user = new User(HAND_PICKED_ID, "Eng", "Ineer", "seq-eng@example.com", "hash", null, null,
                    UserRole.CYBERSECURITY_ENGINEER, organization);
            entities.persist(user);
            return user;
        });
    }

    @AfterEach
    void removeEverythingCreated() {
        transaction.executeWithoutResult(status -> {
            entities.createQuery("delete from PhishingTemplate t where t.createdBy.organization.id = :org")
                    .setParameter("org", ORGANIZATION_ID).executeUpdate();
            entities.createQuery("delete from User u where u.organization.id = :org")
                    .setParameter("org", ORGANIZATION_ID).executeUpdate();
            entities.createQuery("delete from Organization o where o.id = :org")
                    .setParameter("org", ORGANIZATION_ID).executeUpdate();
        });
    }

    @Test
    void handPickedIdIsKept() {
        assertEquals(HAND_PICKED_ID, users.findById(HAND_PICKED_ID).orElseThrow().getId());
    }

    @Test
    void simultaneousUserCreationsGetDistinctIdsAboveHandPickedRows() throws Exception {
        List<Long> ids = runSimultaneously(number -> userService.create(
                new NewUser("User", String.valueOf(number), "seq-" + number + "@example.com", "pass",
                        UserRole.EMPLOYEE), engineer).getId());

        assertAllDistinctAndGenerated(ids);
    }

    @Test
    void simultaneousTemplateCreationsGetDistinctIdsAboveHandPickedRows() throws Exception {
        List<Long> ids = runSimultaneously(number -> {
            PhishingTemplate template = templateService.create(
                    new TemplateRequest("Template " + number, null, null, null, null, null), engineer);
            return template.getId();
        });

        assertAllDistinctAndGenerated(ids);
    }

    private interface Creation {
        Long create(int number);
    }

    private static List<Long> runSimultaneously(Creation creation) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(SIMULTANEOUS_CREATIONS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (int number = 0; number < SIMULTANEOUS_CREATIONS; number++) {
                int current = number;
                Callable<Long> task = () -> {
                    start.await();
                    return creation.create(current);
                };
                results.add(pool.submit(task));
            }
            start.countDown();

            List<Long> ids = new ArrayList<>();
            for (Future<Long> result : results) {
                ids.add(result.get(30, TimeUnit.SECONDS));
            }
            return ids;
        } finally {
            pool.shutdownNow();
        }
    }

    private static void assertAllDistinctAndGenerated(List<Long> ids) {
        Set<Long> distinct = new HashSet<>(ids);
        assertEquals(SIMULTANEOUS_CREATIONS, distinct.size(), "Every creation must get its own ID: " + ids);
        for (Long id : ids) {
            assertNotNull(id);
            assertTrue(id >= SequenceOrAssignedIdGenerator.FIRST_GENERATED_ID,
                    "Generated IDs start above hand-picked rows: " + id);
        }
    }
}
