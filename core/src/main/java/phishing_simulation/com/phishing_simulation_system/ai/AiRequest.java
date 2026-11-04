package phishing_simulation.com.phishing_simulation_system.ai;

import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;

import java.util.List;
import java.util.Objects;

public record AiRequest(Scope scope, String inboundId, String scenario, String persona,
                        String subject, String initialMessage, List<Message> messages) {
    public AiRequest {
        Objects.requireNonNull(scope);
        for (String value : List.of(inboundId, scenario, persona, subject, initialMessage))
            if (value.isBlank()) throw new IllegalArgumentException("Snapshot fields required");
        messages = List.copyOf(messages);
        long previous = -1;
        for (Message message : messages) {
            if (!scope.equals(message.scope()) || message.sequence() <= previous)
                throw new IllegalArgumentException("History must be ordered and belong to one simulation");
            previous = message.sequence();
        }
    }

    public record Message(Scope scope, long sequence, boolean employee, String text) {
        public Message {
            Objects.requireNonNull(scope);
            Objects.requireNonNull(text);
        }
    }
}
