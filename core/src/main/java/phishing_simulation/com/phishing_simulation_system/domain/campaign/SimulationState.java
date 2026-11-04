package phishing_simulation.com.phishing_simulation_system.domain.campaign;

/** Delivery lifecycle, independent of the employee's observed actions. */
public enum SimulationState {
    PENDING,
    SENT,
    COMPLETED,
    CANCELLED
}
