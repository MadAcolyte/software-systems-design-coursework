package com.dev.backend.auth;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Local helper for seeding users by hand (e.g. the first engineer of a new organization).
 * Run it with the password to hash; it prints a value for the users.passwordHash column:
 *
 *   mvnw -pl backend test -Dtest=PasswordHashTool "-Dpassword=YourPassword123"
 *
 * It is skipped during normal builds (no password supplied). Not part of production code.
 */
class PasswordHashTool {
    @Test
    void printPasswordHash() {
        String password = System.getProperty("password");
        Assumptions.assumeTrue(password != null && !password.isBlank(),
                "Pass -Dpassword=... to generate a hash");
        String hash = new PasswordHasher().hash(password.toCharArray());
        System.out.println();
        System.out.println("=== password hash (copy into users.passwordHash) ===");
        System.out.println(hash);
        System.out.println("====================================================");
        // Prove the value round-trips so a seeded user can actually sign in.
        if (!new PasswordHasher().verify(password.toCharArray(), hash)) {
            throw new IllegalStateException("Generated hash failed verification");
        }
    }
}
