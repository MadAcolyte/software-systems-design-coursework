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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static com.dev.backend.user.UserRole.CYBERSECURITY_ANALYST;
import static com.dev.backend.user.UserRole.CYBERSECURITY_ENGINEER;
import static com.dev.backend.user.UserRole.CYBERSECURITY_MANAGER;
import static com.dev.backend.user.UserRole.EMPLOYEE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Quality attribute "Saugumas" (stage I plan): every role tries every protected API operation.
 * Success criterion: 100 % of attempts outside the role are refused with HTTP 403, and every
 * operation the role owns passes the access check (it never answers 401 or 403).
 *
 * <p>The allowed roles below are the specification, written independently of the controllers.
 * Adding an endpoint without a row here leaves it untested, so new endpoints get a new row.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AccessControlMatrixTest {
    private static final long ORGANIZATION_ID = 1L;
    private static final long TARGET_USER_ID = 4L;
    private static final long TEMPLATE_ID = 1L;
    private static final String EMPTY_BODY = "{}";
    private static final String AI_SETTINGS_BODY =
            "{\"geminiModel\":\"gemini-test\",\"maxReplies\":2,\"maxGenerationAttempts\":2}";
    /** Hashing is deliberately slow, so the shared test password is hashed once. */
    private static final String PASSWORD_HASH = new PasswordHasher().hash("test".toCharArray());

    private static final Set<UserRole> ENGINEER = Set.of(CYBERSECURITY_ENGINEER);
    private static final Set<UserRole> MANAGER = Set.of(CYBERSECURITY_MANAGER);
    private static final Set<UserRole> ANALYST = Set.of(CYBERSECURITY_ANALYST);
    private static final Set<UserRole> STAFF_EMPLOYEE = Set.of(EMPLOYEE);
    private static final Set<UserRole> MANAGER_OR_ANALYST = Set.of(CYBERSECURITY_MANAGER, CYBERSECURITY_ANALYST);
    private static final Set<UserRole> ENGINEER_OR_MANAGER = Set.of(CYBERSECURITY_ENGINEER, CYBERSECURITY_MANAGER);
    private static final Set<UserRole> EVERY_ROLE = Set.of(UserRole.values());

    @Autowired WebApplicationContext context;
    @Autowired FilterChainProxy security;
    @Autowired AuthService auth;
    @Autowired EntityManager entities;

    private MockMvc mvc;
    private final Map<UserRole, User> userByRole = new EnumMap<>(UserRole.class);
    private Long campaignId;
    private Long trainingId;
    private Long assignmentId;

    /** One protected operation and the roles allowed to call it. {c}, {t} and {a} are filled in per run. */
    record Rule(HttpMethod method, String path, Set<UserRole> allowedRoles, String body) {
        Rule(HttpMethod method, String path, Set<UserRole> allowedRoles) {
            this(method, path, allowedRoles, EMPTY_BODY);
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    static List<Rule> rules() {
        return List.of(
                new Rule(HttpMethod.GET, "/auth/me", EVERY_ROLE),
                new Rule(HttpMethod.POST, "/auth/logout", EVERY_ROLE),

                new Rule(HttpMethod.GET, "/users", ENGINEER),
                new Rule(HttpMethod.GET, "/users/" + TARGET_USER_ID, ENGINEER),
                new Rule(HttpMethod.POST, "/users", ENGINEER),
                new Rule(HttpMethod.PUT, "/users/" + TARGET_USER_ID, ENGINEER),
                new Rule(HttpMethod.DELETE, "/users/" + TARGET_USER_ID, ENGINEER),
                new Rule(HttpMethod.GET, "/users/directory", MANAGER),

                new Rule(HttpMethod.GET, "/templates", ENGINEER_OR_MANAGER),
                new Rule(HttpMethod.GET, "/templates/" + TEMPLATE_ID, ENGINEER_OR_MANAGER),
                new Rule(HttpMethod.POST, "/templates", ENGINEER),
                new Rule(HttpMethod.PUT, "/templates/" + TEMPLATE_ID, ENGINEER),
                new Rule(HttpMethod.DELETE, "/templates/" + TEMPLATE_ID, ENGINEER),

                new Rule(HttpMethod.GET, "/config/ai", ENGINEER),
                // Jackson rejects missing numeric fields before the access check, so send a valid body.
                new Rule(HttpMethod.PUT, "/config/ai", ENGINEER, AI_SETTINGS_BODY),
                new Rule(HttpMethod.GET, "/gmail/connection/status", ENGINEER),
                new Rule(HttpMethod.POST, "/gmail/connection/authorize", ENGINEER),
                new Rule(HttpMethod.DELETE, "/gmail/connection", ENGINEER),

                new Rule(HttpMethod.GET, "/campaigns", MANAGER_OR_ANALYST),
                new Rule(HttpMethod.GET, "/campaigns/{c}", MANAGER_OR_ANALYST),
                new Rule(HttpMethod.GET, "/campaigns/{c}/summary", MANAGER_OR_ANALYST),
                new Rule(HttpMethod.POST, "/campaigns", MANAGER),
                new Rule(HttpMethod.PUT, "/campaigns/{c}", MANAGER),
                new Rule(HttpMethod.DELETE, "/campaigns/{c}", MANAGER),
                new Rule(HttpMethod.POST, "/campaigns/{c}/start", ANALYST),
                new Rule(HttpMethod.POST, "/campaigns/{c}/pause", ANALYST),
                new Rule(HttpMethod.POST, "/campaigns/{c}/resume", ANALYST),
                new Rule(HttpMethod.POST, "/campaigns/{c}/complete", ANALYST),
                new Rule(HttpMethod.POST, "/campaigns/{c}/send", ANALYST),
                new Rule(HttpMethod.GET, "/campaigns/{c}/deliveries", ANALYST),

                new Rule(HttpMethod.GET, "/api/analyst/trainings", ANALYST),
                new Rule(HttpMethod.GET, "/api/analyst/employees", ANALYST),
                new Rule(HttpMethod.POST, "/api/analyst/trainings", ANALYST),
                new Rule(HttpMethod.GET, "/api/analyst/trainings/{t}", ANALYST),
                new Rule(HttpMethod.PUT, "/api/analyst/trainings/{t}", ANALYST),
                new Rule(HttpMethod.DELETE, "/api/analyst/trainings/{t}", ANALYST),
                new Rule(HttpMethod.POST, "/api/analyst/trainings/{t}/assignments", ANALYST),

                new Rule(HttpMethod.GET, "/api/employee/results", STAFF_EMPLOYEE),
                new Rule(HttpMethod.GET, "/api/employee/training-assignments", STAFF_EMPLOYEE),
                new Rule(HttpMethod.GET, "/api/employee/training-assignments/{a}", STAFF_EMPLOYEE),
                new Rule(HttpMethod.POST, "/api/employee/training-assignments/{a}/acknowledge", STAFF_EMPLOYEE),
                new Rule(HttpMethod.GET, "/api/employee/trainings/{t}/rating", STAFF_EMPLOYEE),
                new Rule(HttpMethod.POST, "/api/employee/trainings/{t}/rating", STAFF_EMPLOYEE),
                new Rule(HttpMethod.PUT, "/api/employee/trainings/{t}/rating", STAFF_EMPLOYEE),
                new Rule(HttpMethod.DELETE, "/api/employee/trainings/{t}/rating", STAFF_EMPLOYEE));
    }

    /** Every rule combined with every role: the full matrix of attempts. */
    static Stream<Arguments> attempts() {
        List<Arguments> attempts = new ArrayList<>();
        for (Rule rule : rules()) {
            for (UserRole role : UserRole.values()) {
                attempts.add(Arguments.of(rule, role));
            }
        }
        return attempts.stream();
    }

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();

        Organization organization = new Organization(ORGANIZATION_ID);
        entities.persist(organization);
        User engineer = persist(user(1L, CYBERSECURITY_ENGINEER, organization));
        User manager = persist(user(2L, CYBERSECURITY_MANAGER, organization));
        User analyst = persist(user(3L, CYBERSECURITY_ANALYST, organization));
        User employee = persist(user(TARGET_USER_ID, EMPLOYEE, organization));

        PhishingTemplate template = new PhishingTemplate(TEMPLATE_ID, "Seminar", null, "Subject", "<p>Body</p>",
                null, null, null, null, engineer);
        entities.persist(template);
        Campaign campaign = new Campaign("Campaign", template, manager, analyst, List.of(employee));
        entities.persist(campaign);
        Training training = new Training("Phishing basics", "Description", "Content", null, analyst, Instant.now());
        entities.persist(training);
        TrainingAssignment assignment = new TrainingAssignment(training, employee, analyst, Instant.now());
        entities.persist(assignment);
        entities.flush();

        campaignId = campaign.getId();
        trainingId = training.getId();
        assignmentId = assignment.getId();
        for (User user : List.of(engineer, manager, analyst, employee)) {
            userByRole.put(user.getRole(), user);
        }
    }

    @ParameterizedTest(name = "{1} -> {0}")
    @MethodSource("attempts")
    void roleIsAllowedOnlyWhereTheSpecificationSays(Rule rule, UserRole role) throws Exception {
        int status = perform(rule, bearerFor(userByRole.get(role)));

        if (rule.allowedRoles().contains(role)) {
            assertNotEquals(401, status, role + " must stay signed in for " + rule);
            assertNotEquals(403, status, role + " must be allowed to " + rule);
        } else {
            assertEquals(403, status, role + " must be refused " + rule);
        }
    }

    @ParameterizedTest(name = "anonymous -> {0}")
    @MethodSource("rules")
    void requestWithoutTokenIsRefused(Rule rule) throws Exception {
        assertEquals(401, perform(rule, null));
    }

    private int perform(Rule rule, String bearer) throws Exception {
        String path = rule.path()
                .replace("{c}", campaignId.toString())
                .replace("{t}", trainingId.toString())
                .replace("{a}", assignmentId.toString());
        var request = request(rule.method(), path).contentType("application/json").content(rule.body());
        if (bearer != null) {
            request.header("Authorization", bearer);
        }
        return mvc.perform(request).andReturn().getResponse().getStatus();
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
                PASSWORD_HASH, null, Instant.now(), role, organization);
    }
}
