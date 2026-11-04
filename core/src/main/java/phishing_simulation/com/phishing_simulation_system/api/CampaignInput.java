package phishing_simulation.com.phishing_simulation_system.api;

public record CampaignInput(String name, Long templateId, Long analystId, java.time.Instant startsAt,
                            java.time.Instant endsAt, java.util.List<Long> employeeIds) {
}
