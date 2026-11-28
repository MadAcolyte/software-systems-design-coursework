package com.dev.desktop.campaign;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What the Results screen shows for one campaign: counts by outcome and delivery status, and every employee. */
public record CampaignSummary(int targeted, Map<Outcome, Integer> outcomes, Map<DeliveryStatus, Integer> deliveries,
                              List<ParticipantResult> participants) {
    public CampaignSummary {
        outcomes = Map.copyOf(outcomes);
        deliveries = Map.copyOf(deliveries);
        participants = List.copyOf(participants);
    }

    public int count(Outcome outcome) {
        return outcomes.getOrDefault(outcome, 0);
    }

    public int count(DeliveryStatus status) {
        return deliveries.getOrDefault(status, 0);
    }

    /** FAILED means the employee fell for the simulation; it is not a delivery failure. */
    public enum Outcome {
        UNDETERMINED("No response"), FAILED("Failed"), SUCCESSFUL_DETECTION("Successful detection");

        private final String label;

        Outcome(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum DeliveryStatus {
        PENDING("Pending"), PROCESSING("Processing"), SENT("Sent"), FAILED("Failed"), UNKNOWN("Unknown");

        private final String label;

        DeliveryStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum ParticipantState {
        PENDING("Pending"), SENT("Sent"), COMPLETED("Completed");

        private final String label;

        ParticipantState(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record ParticipantResult(long id, String name, String surname, String email, ParticipantState state,
                                    Outcome outcome, Instant sentAt) {
        public String employee() {
            return (name + " " + surname).trim() + " <" + email + ">";
        }
    }
}
