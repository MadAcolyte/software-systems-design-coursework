package phishing_simulation.com.phishing_simulation_system.ai;

@FunctionalInterface
public interface AiGenerator {
    String generate(AiRequest request) throws ProviderFailure;
}
