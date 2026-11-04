package phishing_simulation.com.phishing_simulation_system.desktop.api;

import java.util.List;

public final class HistoryDto {
    private HistoryDto() {}
    public record Message(String id, String direction, String kind, String content, String state,
                          String provider, String receivedAt, String createdAt, String sentAt,
                          long eventSequence, String error) {
        public Message {
            state = WireValues.required(state, "state");
            createdAt = WireValues.timestamp(createdAt);
            receivedAt = WireValues.timestamp(receivedAt);
            sentAt = WireValues.timestamp(sentAt);
        }
    }
    public record Event(long sequence, String registeredAt, String kind, String state, String reason) {
        public Event {
            registeredAt = WireValues.timestamp(registeredAt);
        }
    }
    public record Retry(boolean eligible, String reason) {}
    public record Work(String id, String kind, String state, int attempts, String error, Retry retry,
                       String reconciliationStatus, int reconciliations, String reconciledAt) {
        public Work {
            id = WireValues.required(id, "id");
            kind = WireValues.required(kind, "kind");
            state = WireValues.required(state, "state");
            reconciledAt = WireValues.timestamp(reconciledAt);
        }
    }
    public record Report(String id, long simulationId, String reporter, String embeddedMessageId,
                         String outboundId, String reason, String registeredAt, Long eventId) {
        public Report { registeredAt = WireValues.timestamp(registeredAt); }
    }
    public record Messages(List<Message> items, boolean truncated) {
        public Messages { items = WireValues.items(items); }
    }
    public record Events(List<Event> items, boolean truncated) {
        public Events { items = WireValues.items(items); }
    }
    public record Works(List<Work> items, boolean truncated) {
        public Works { items = WireValues.items(items); }
    }
    public record Reports(List<Report> items, boolean truncated) {
        public Reports { items = WireValues.items(items); }
    }
}
