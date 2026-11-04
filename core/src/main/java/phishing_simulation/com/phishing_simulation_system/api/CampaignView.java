package phishing_simulation.com.phishing_simulation_system.api;

public record CampaignView(long id, String name,
                           phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignStatus status,
                           long templateId, long managerId, long analystId, java.time.Instant startsAt,
                           java.time.Instant endsAt, java.time.Instant createdAt, java.util.List<Long> employeeIds,
                           java.time.Instant completedAt,
                           phishing_simulation.com.phishing_simulation_system.domain.campaign.CampaignCompletionReason completionReason) {
}
