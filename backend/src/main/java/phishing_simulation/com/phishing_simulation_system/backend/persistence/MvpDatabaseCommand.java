package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;

import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/**
 * Explicit migration or seed command. No destructive reset command is exposed.
 */
public final class MvpDatabaseCommand {
    private MvpDatabaseCommand() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || !(args[0].equals("migrate") || args[0].equals("seed") || args[0].equals("prepare-recipient")))
            throw new IllegalArgumentException("Usage: migrate | seed | prepare-recipient");
        var env = System.getenv();
        // Validate seed opt-in before connecting or migrating.
        DemoSeedSettings seed = args[0].equals("seed") ? DemoSeedSettings.from(env) : null;
        var settings = MvpDatabaseSettings.from(env);
        if (args[0].equals("prepare-recipient")) {
            prepareRecipient(settings, env.get("MVP_TEST_RECIPIENT"));
            return;
        }
        if (seed == null) {
            MvpPersistence.migrations(settings).migrate();
            return;
        }
        // Migration and seed paths are separate. Seed only validates an already migrated schema.
        MvpPersistence.migrations(settings).validate();
        try (var factory = MvpPersistence.validate(settings)) {
            new DemoSeeder(factory, Clock.systemUTC(), new PasswordHasher()).seed(seed);
        }
    }

    /**
     * Explicit local setup: adds one employee to the existing organization without changing history.
     */
    private static void prepareRecipient(MvpDatabaseSettings settings, String address) {
        String email = address == null ? "" : address.strip().toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+") || email.endsWith(".invalid"))
            throw new IllegalArgumentException("MVP_TEST_RECIPIENT must be a controlled real email address");
        try (var factory = MvpPersistence.open(settings); var em = factory.createEntityManager()) {
            em.getTransaction().begin();
            try {
                Organization org = em.createQuery("from Organization where code = 'a'", Organization.class)
                        .getResultStream().findFirst().orElseThrow(() -> new IllegalStateException("Prepare organization a and its manager/analyst accounts first"));
                var existing = em.createQuery("from User where organization = :org and email = :email", User.class)
                        .setParameter("org", org).setParameter("email", email).getResultStream().findFirst();
                if (existing.isPresent()) {
                    User user = existing.get();
                    if (user.getUserRole() != UserRole.EMPLOYEE || !user.canLogin() || user.getDeletedAt() != null)
                        throw new IllegalStateException("Existing recipient is not an eligible employee");
                } else {
                    char[] randomPassword = UUID.randomUUID().toString().toCharArray();
                    String hash;
                    try {
                        hash = new PasswordHasher().hash(randomPassword);
                    } finally {
                        Arrays.fill(randomPassword, '\0');
                    }
                    Instant now = Instant.now();
                    User user = new User(org, "Live", "Test recipient", email, hash, UserRole.EMPLOYEE, now, AccountStatus.ACTIVE);
                    user.verifyEmail(now);
                    em.persist(user);
                }
                em.getTransaction().commit();
                System.out.println("Controlled recipient is available in organization a. No campaign started or email sent.");
            } catch (RuntimeException failure) {
                if (em.getTransaction().isActive()) em.getTransaction().rollback();
                throw failure;
            }
        }
    }
}
