package phishing_simulation.com.phishing_simulation_system.domain.repository;

import java.time.Instant;
import phishing_simulation.com.phishing_simulation_system.api.ResultHistory.*;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;

/** Every operation authorizes the campaign and organization before reading descendants. */
public interface ResultsReadRepository {
    Execution execution(ActorContext actor, long campaign, Instant now);
    Summary summary(ActorContext actor, long campaign);
    Page<OrganizationRepository.ResultView> results(ActorContext actor, long campaign, long afterId, int limit);
    OrganizationRepository.ResultView result(ActorContext actor, long result);
    Page<Message> conversation(ActorContext actor, long result);
    Page<Event> events(ActorContext actor, long result);
    Page<Work> work(ActorContext actor, long result, Instant now);
}
