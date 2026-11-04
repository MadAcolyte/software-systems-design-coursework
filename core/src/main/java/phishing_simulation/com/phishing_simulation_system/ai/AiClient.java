package phishing_simulation.com.phishing_simulation_system.ai;

/**
 * Validated application boundary; candidate acceptance is never evidence of delivery.
 */
@FunctionalInterface
public interface AiClient {

    AiAttempt generateReply(AiRequest request);

    default String model() {
        return "unavailable";
    }
}
