package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.LockModeType;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.Campaign;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignSchedule;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Insert-only, stable keys. Existing passwords, addresses, schedules and history are never updated.
 */
public final class DemoSeeder {
    private final EntityManagerFactory factory;
    private final Clock clock;
    private final PasswordHasher passwords;

    public DemoSeeder(EntityManagerFactory factory, Clock clock, PasswordHasher passwords) {
        this.factory = Objects.requireNonNull(factory);
        this.clock = Objects.requireNonNull(clock);
        this.passwords = Objects.requireNonNull(passwords);
    }

    private static <T> T byKey(EntityManager em, Class<T> type, String key) {
        return em.createQuery("from " + type.getSimpleName() + " where seedKey = :key", type)
                .setParameter("key", key).getResultStream().findFirst().orElse(null);
    }

    public void seed(DemoSeedSettings settings) {
        try (EntityManager em = factory.createEntityManager()) {
            em.getTransaction().begin();
            try {
                for (String code : List.of("a", "b")) {
                    Organization org = em.createQuery("from Organization where code = :code", Organization.class)
                            .setParameter("code", code).getResultStream().findFirst().orElse(null);
                    if (org == null) {
                        org = new Organization(code, "Demo organization " + code.toUpperCase(Locale.ROOT));
                        em.persist(org);
                    }
                    // Serializes repeat runs for an existing organization; concurrent first initialization fails safely on unique keys.
                    em.lock(org, LockModeType.PESSIMISTIC_WRITE);
                    User manager = user(em, org, "manager", "manager@" + code + ".example.invalid", UserRole.CYBERSECURITY_MANAGER, settings);
                    User analyst = user(em, org, "analyst", "analyst@" + code + ".example.invalid", UserRole.CYBERSECURITY_ANALYST, settings);
                    List<User> employees = new ArrayList<>();
                    List<String> addresses = code.equals("a") ? settings.recipientsA()
                            : List.of("employee1@b.example.invalid", "employee2@b.example.invalid", "employee3@b.example.invalid");
                    for (int i = 0; i < addresses.size(); i++)
                        employees.add(user(em, org, "employee-" + (i + 1), addresses.get(i), UserRole.EMPLOYEE, settings));
                    String templateKey = "demo-" + code + "-template";
                    PhishingTemplate template = byKey(em, PhishingTemplate.class, templateKey);
                    if (template == null) {
                        template = new PhishingTemplate("Demo account notice", "Review your training account",
                                "Review your account using {{TRAINING_LINK}}", null, 1, manager);
                        template.configureDemo(templateKey, "A fictional internal account review; no sensitive data requests.",
                                "A polite fictional IT support assistant.");
                        em.persist(template);
                    }
                    String key = "demo-" + code + "-campaign-" + settings.campaignKey();
                    if (byKey(em, Campaign.class, key) == null) {
                        Instant now = clock.instant();
                        Campaign campaign = new Campaign("Demo " + code + " " + settings.campaignKey(), template, manager, analyst,
                                new CampaignSchedule(now.plus(Duration.ofHours(1)), now.plus(Duration.ofDays(7))), now);
                        campaign.setSeedKey(key);
                        for (User employee : employees)
                            campaign.addTarget(employee, campaign.getSchedule().getStartsAt());
                        em.persist(campaign);
                    }
                }
                em.getTransaction().commit();
            } catch (RuntimeException failure) {
                if (em.getTransaction().isActive()) em.getTransaction().rollback();
                throw failure;
            }
        }
    }

    private User user(EntityManager em, Organization org, String suffix, String email, UserRole role, DemoSeedSettings settings) {
        String key = "demo-" + org.getCode() + "-" + suffix;
        User user = byKey(em, User.class, key);
        if (user != null) {
            org.requireSame(user.getOrganization());
            return user;
        }
        char[] password = settings.password().toCharArray();
        try {
            user = new User(org, "Demo", suffix, email, passwords.hash(password), role, clock.instant(), AccountStatus.ACTIVE);
        } finally {
            Arrays.fill(password, '\0');
        }
        user.setSeedKey(key);
        user.verifyEmail(clock.instant());
        em.persist(user);
        return user;
    }
}
