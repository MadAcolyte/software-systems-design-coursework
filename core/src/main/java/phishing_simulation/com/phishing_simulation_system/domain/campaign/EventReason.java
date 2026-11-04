package phishing_simulation.com.phishing_simulation_system.domain.campaign;

public enum EventReason {
    OBSERVATION, FIRST_ACTION, TERMINAL_OUTCOME, DUPLICATE, DELIVERY_NOT_CONFIRMED,
    CANCELLED, CAMPAIGN_NOT_RUNNING, BEFORE_START, EXPIRED
}
