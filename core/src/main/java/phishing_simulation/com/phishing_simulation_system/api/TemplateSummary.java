package phishing_simulation.com.phishing_simulation_system.api;

public record TemplateSummary(long id, String title, String subjectLine, int complexityLevel,
                              String scenario, String persona) {
}
