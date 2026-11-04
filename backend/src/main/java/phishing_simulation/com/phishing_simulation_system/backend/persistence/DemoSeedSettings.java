package phishing_simulation.com.phishing_simulation_system.backend.persistence;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record DemoSeedSettings(boolean enabled, String password, List<String> recipientsA, String campaignKey) {
    public DemoSeedSettings {
        if (!enabled) throw new IllegalArgumentException("Set MVP_DEMO_SEED_ENABLED=true explicitly");
        if (password == null || password.isBlank()) throw new IllegalArgumentException("MVP_DEMO_PASSWORD is required");
        recipientsA = List.copyOf(recipientsA.stream().map(s -> s.strip().toLowerCase(Locale.ROOT)).toList());
        if (recipientsA.size() < 3 || recipientsA.stream().distinct().count() != recipientsA.size()
                || recipientsA.stream().anyMatch(s -> !s.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")))
            throw new IllegalArgumentException("Provide at least three distinct controlled MVP_DEMO_A_RECIPIENTS");
        if (campaignKey == null || !campaignKey.matches("[a-zA-Z0-9-]{1,40}"))
            throw new IllegalArgumentException("Invalid demo campaign key");
    }

    public static DemoSeedSettings from(Map<String, String> env) {
        return new DemoSeedSettings("true".equals(env.get("MVP_DEMO_SEED_ENABLED")), env.get("MVP_DEMO_PASSWORD"),
                Arrays.asList(env.getOrDefault("MVP_DEMO_A_RECIPIENTS", "").split(",", -1)),
                env.getOrDefault("MVP_DEMO_CAMPAIGN_KEY", "initial"));
    }

    @Override
    public String toString() {
        return "DemoSeedSettings[credentials redacted]";
    }
}
