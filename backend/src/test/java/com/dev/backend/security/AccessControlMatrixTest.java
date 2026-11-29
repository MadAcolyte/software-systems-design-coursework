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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.dev.backend.user.UserRole.CYBERSECURITY_ANALYST;
import static com.dev.backend.user.UserRole.CYBERSECURITY_ENGINEER;
import static com.dev.backend.user.UserRole.CYBERSECURITY_MANAGER;
import static com.dev.backend.user.UserRole.EMPLOYEE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Quality attribute "Security" (stage I plan): every role tries every protected API operation.
 *
 * <p>Success criterion: 100 % of attempts outside a role are refused (HTTP 403), every request
 * without a token is refused (HTTP 401), and every operation a role owns passes the access check.
 *
 * <p>How to read it: {@link #OPERATIONS} is the permission table, written by hand from the
 * specification, not copied from the controllers. Each row is one API operation and the roles
 * allowed to call it. The three tests below turn that table into individual requests:
 * <ul>
 *   <li>{@code allowedRoleGetsPastTheAccessCheck} - every allowed role, per operation;</li>
 *   <li>{@code otherRoleIsRefused} - every remaining role, per operation;</li>
 *   <li>{@code requestWithoutTokenIsRefused} - no token at all, per operation.</li>
 * </ul>
 * 45 operations x 4 roles + 45 anonymous requests = 225 checks.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AccessControlMatrixTest {
    private static final String PASSWORD = "test";
    /** Hashing is deliberately slow, so the shared test password is hashed only once. */
    private static final String PASSWORD_HASH = new PasswordHasher().hash(PASSWORD.toCharArray());

    // Fixed IDs used directly in the paths below.
    private static final long EMPLOYEE_ID = 4L;
    private static final long TEMPLATE_ID = 1L;
    // Generated IDs: written as placeholders in the paths and filled in after the data is saved.
    private static final String CAMPAIGN_ID = "{campaignId}";
    private static final String TRAINING_ID = "{trainingId}";
    private static final String ASSIGNMENT_ID = "{assignmentId}";

    private static final Set<UserRole> EVERY_ROLE = Set.of(UserRole.values());
    private static final Set<UserRole> ENGINEER = Set.of(CYBERSECURITY_ENGINEER);
    private static final Set<UserRole> MANAGER = Set.of(CYBERSECURITY_MANAGER);
    private static final Set<UserRole> ANALYST = Set.of(CYBERSECURITY_ANALYST);
    private static final Set<UserRole> EMPLOYEE_ONLY = Set.of(EMPLOYEE);
    private static final Set<UserRole> ENGINEER_OR_MANAGER = Set.of(CYBERSECURITY_ENGINEER, CYBERSECURITY_MANAGER);
    private static final Set<UserRole> MANAGER_OR_ANALYST = Set.of(CYBERSECURITY_MANAGER, CYBERSECURITY_ANALYST);

    /** The request body is parsed before the access check, so this endpoint needs a valid one. */
    private static final String VALID_AI_SETTINGS =
            "{\"geminiModel\":\"gemini-test\",\"maxReplies\":2,\"maxGenerationAttempts\":2}";

    /** One protected API operation and the roles the specification allows to call it. */
    record Operation(HttpMethod method, String path, Set<UserRole> allowedRoles, String jsonBody) {
        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    /** The permission table. A new endpoint needs a new row here, otherwise it stays untested. */
    private static final List<Operation> OPERATIONS = List.of(
            // Signed-in user's own session
            get("/auth/me", EVERY_ROLE),
            post("/auth/logout", EVERY_ROLE),

            // Users: managed by the engineer; the manager only picks people for campaigns
            get("/users", ENGINEER),
            get("/users/" + EMPLOYEE_ID, ENGINEER),
            post("/users", ENGINEER),
            put("/users/" + EMPLOYEE_ID, ENGINEER),
            delete("/users/" + EMPLOYEE_ID, ENGINEER),
            get("/users/directory", MANAGER),

            // Phishing templates: the engineer edits, the manager reads them to plan campaigns
            get("/templates", ENGINEER_OR_MANAGER),
            get("/templates/" + TEMPLATE_ID, ENGINEER_OR_MANAGER),
            post("/templates", ENGINEER),
            put("/templates/" + TEMPLATE_ID, ENGINEER),
            delete("/templates/" + TEMPLATE_ID, ENGINEER),

            // Technical settings: AI and the Gmail connection
            get("/config/ai", ENGINEER),
            new Operation(HttpMethod.PUT, "/config/ai", ENGINEER, VALID_AI_SETTINGS),
            get("/gmail/connection/status", ENGINEER),
            post("/gmail/connection/authorize", ENGINEER),
            delete("/gmail/connection", ENGINEER),

            // Campaigns: the manager plans them, the assigned analyst runs them
            get("/campaigns", MANAGER_OR_ANALYST),
            get("/campaigns/" + CAMPAIGN_ID, MANAGER_OR_ANALYST),
            get("/campaigns/" + CAMPAIGN_ID + "/summary", MANAGER_OR_ANALYST),
            post("/campaigns", MANAGER),
            put("/campaigns/" + CAMPAIGN_ID, MANAGER),
            delete("/campaigns/" + CAMPAIGN_ID, MANAGER),
            post("/campaigns/" + CAMPAIGN_ID + "/start", ANALYST),
            post("/campaigns/" + CAMPAIGN_ID + "/pause", ANALYST),
            post("/campaigns/" + CAMPAIGN_ID + "/resume", ANALYST),
            post("/campaigns/" + CAMPAIGN_ID + "/complete", ANALYST),
            post("/campaigns/" + CAMPAIGN_ID + "/send", ANALYST),
            get("/campaigns/" + CAMPAIGN_ID + "/deliveries", ANALYST),

            // Trainings: the analyst creates and assigns them
            get("/api/analyst/trainings", ANALYST),
            get("/api/analyst/employees", ANALYST),
            post("/api/analyst/trainings", ANALYST),
            get("/api/analyst/trainings/" + TRAINING_ID, ANALYST),
            put("/api/analyst/trainings/" + TRAINING_ID, ANALYST),
            delete("/api/analyst/trainings/" + TRAINING_ID, ANALYST),
            post("/api/analyst/trainings/" + TRAINING_ID + "/assignments", ANALYST),

            // Employee: own results, assigned trainings and their ratings
            get("/api/employee/results", EMPLOYEE_ONLY),
            get("/api/employee/training-assignments", EMPLOYEE_ONLY),
            get("/api/employee/training-assignments/" + ASSIGNMENT_ID, EMPLOYEE_ONLY),
            post("/api/employee/training-assignments/" + ASSIGNMENT_ID + "/acknowledge", EMPLOYEE_ONLY),
            get("/api/employee/trainings/" + TRAINING_ID + "/rating", EMPLOYEE_ONLY),
            post("/api/employee/trainings/" + TRAINING_ID + "/rating", EMPLOYEE_ONLY),
            put("/api/employee/trainings/" + TRAINING_ID + "/rating", EMPLOYEE_ONLY),
            delete("/api/employee/trainings/" + TRAINING_ID + "/rating", EMPLOYEE_ONLY));

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    private MockMvc mvc;
    private final Map<UserRole, User> userByRole = new EnumMap<>(UserRole.class);
    private final Map<String, String> generatedIds = new HashMap<>();

    /** One organization with one user per role, and one record of each kind the paths point to. */
    @BeforeEach
    void createOrganizationWithOneUserPerRole() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();

        Organization organization = persist(new Organization(1L));
        User engineer = persist(user(1L, CYBERSECURITY_ENGINEER, organization));
        User manager = persist(user(2L, CYBERSECURITY_MANAGER, organization));
        User analyst = persist(user(3L, CYBERSECURITY_ANALYST, organization));
        User employee = persist(user(EMPLOYEE_ID, EMPLOYEE, organization));
        for (User user : List.of(engineer, manager, analyst, employee)) {
            userByRole.put(user.getRole(), user);
        }

        PhishingTemplate template = persist(new PhishingTemplate(TEMPLATE_ID, "Seminar", null, "Subject",
                "<p>Body</p>", null, null, null, null, engineer));
        Campaign campaign = persist(new Campaign("Campaign", template, manager, analyst, List.of(employee)));
        Training training = persist(new Training("Phishing basics", "Description", "Content", null,
                analyst, Instant.now()));
        TrainingAssignment assignment = persist(new TrainingAssignment(training, employee, analyst, Instant.now()));
        entities.flush();

        generatedIds.put(CAMPAIGN_ID, campaign.getId().toString());
        generatedIds.put(TRAINING_ID, training.getId().toString());
        generatedIds.put(ASSIGNMENT_ID, assignment.getId().toString());
    }

    @ParameterizedTest(name = "{1} may {0}")
    @MethodSource("allowedAttempts")
    void allowedRoleGetsPastTheAccessCheck(Operation operation, UserRole role) throws Exception {
        int status = send(operation, userByRole.get(role));

        // The operation itself may still answer 400 or 404 for the test data; only the access check matters here.
        assertNotEquals(401, status, role + " must stay signed in for " + operation);
        assertNotEquals(403, status, role + " must be allowed to " + operation);
    }

    @ParameterizedTest(name = "{1} may not {0}")
    @MethodSource("forbiddenAttempts")
    void otherRoleIsRefused(Operation operation, UserRole role) throws Exception {
        assertEquals(403, send(operation, userByRole.get(role)), role + " must be refused " + operation);
    }

    @ParameterizedTest(name = "no token -> {0}")
    @MethodSource("operations")
    void requestWithoutTokenIsRefused(Operation operation) throws Exception {
        assertEquals(401, send(operation, null));
    }

    static List<Operation> operations() {
        return OPERATIONS;
    }

    /** Every operation paired with each role the table allows. */
    static List<Arguments> allowedAttempts() {
        List<Arguments> attempts = new ArrayList<>();
        for (Operation operation : OPERATIONS) {
            for (UserRole role : operation.allowedRoles()) {
                attempts.add(Arguments.of(operation, role));
            }
        }
        return attempts;
    }

    /** Every operation paired with each role the table does not allow. */
    static List<Arguments> forbiddenAttempts() {
        List<Arguments> attempts = new ArrayList<>();
        for (Operation operation : OPERATIONS) {
            for (UserRole role : UserRole.values()) {
                if (!operation.allowedRoles().contains(role)) {
                    attempts.add(Arguments.of(operation, role));
                }
            }
        }
        return attempts;
    }

    /** Sends the operation as the given user, or without a token when the user is null. Returns the HTTP status. */
    private int send(Operation operation, User user) throws Exception {
        MockHttpServletRequestBuilder request = request(operation.method(), pathWithIds(operation.path()))
                .contentType("application/json")
                .content(operation.jsonBody());
        if (user != null) {
            String token = auth.login(user.getEmail(), PASSWORD.toCharArray()).accessToken();
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private String pathWithIds(String path) {
        String resolved = path;
        for (Map.Entry<String, String> id : generatedIds.entrySet()) {
            resolved = resolved.replace(id.getKey(), id.getValue());
        }
        return resolved;
    }

    private static Operation get(String path, Set<UserRole> allowedRoles) {
        return new Operation(HttpMethod.GET, path, allowedRoles, "{}");
    }

    private static Operation post(String path, Set<UserRole> allowedRoles) {
        return new Operation(HttpMethod.POST, path, allowedRoles, "{}");
    }

    private static Operation put(String path, Set<UserRole> allowedRoles) {
        return new Operation(HttpMethod.PUT, path, allowedRoles, "{}");
    }

    private static Operation delete(String path, Set<UserRole> allowedRoles) {
        return new Operation(HttpMethod.DELETE, path, allowedRoles, "{}");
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
