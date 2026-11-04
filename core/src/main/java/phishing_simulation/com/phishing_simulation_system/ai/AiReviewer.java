package phishing_simulation.com.phishing_simulation_system.ai;

@FunctionalInterface
public interface AiReviewer {
    Review review(AiRequest request, String candidate) throws ProviderFailure;

    record Review(boolean scenarioRelevant, boolean personaConsistent,
                  boolean withinSimulationBoundaries, String reason) {
        public Review {
            if (reason == null || reason.matches("(?U)\\s*") || reason.codePointCount(0, reason.length()) > 300)
                throw new IllegalArgumentException("Bounded review reason required");
        }

        public boolean approved() {
            return scenarioRelevant && personaConsistent && withinSimulationBoundaries;
        }
    }
}
