package phishing_simulation.com.phishing_simulation_system.desktop.api;

import java.util.List;

public record ExecutionDto(String subject, String scenario, String persona, boolean snapshot,
                           long pending, long sending, boolean canStart, boolean canPause,
                           boolean canResume, boolean canComplete) {
    public record Summary(long targeted, long confirmedSent, long undetermined, long failed,
                          long successfulDetection, long noResponse, long cancelled,
                          long deliveryFailed, long deliveryUncertain, long aiFailed) {}
    public record Participant(long id, long campaignId, long employeeId, String state,
                              String outcome, String sentAt, String completedAt) {
        public Participant {
            state = WireValues.required(state, "state");
            outcome = WireValues.required(outcome, "outcome");
            sentAt = WireValues.timestamp(sentAt);
            completedAt = WireValues.timestamp(completedAt);
        }
    }
    public record Participants(List<Participant> items, boolean truncated) {
        public Participants {
            items = WireValues.items(items);
        }
    }
}
