package phishing_simulation.com.phishing_simulation_system.ai;

import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * Does not read mutable templates or global conversation history.
 */
public class AiRequestFactory {
    public AiRequest build(DurableWorkRepository.Scope scope, DurableWorkRepository.ReplyContext snapshot) {
        List<AiRequest.Message> history = new ArrayList<>();
        long sequence = 0;
        for (var turn : snapshot.history())
            history.add(new AiRequest.Message(scope, sequence++, turn.employee(), turn.content()));
        return new AiRequest(scope, snapshot.inboundId(), snapshot.scenario(), snapshot.persona(),
                snapshot.subject(), snapshot.initialMessage(), history);
    }
}
