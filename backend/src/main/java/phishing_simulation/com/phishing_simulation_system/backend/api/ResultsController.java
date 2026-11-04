package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.ResultHistory.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.ResultsReadRepository;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;

import java.time.Clock;

@RestController
public class ResultsController {
    private final ResultsReadRepository repository;
    private final Clock clock;

    public ResultsController(ResultsReadRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @GetMapping("/api/campaigns/{id}/summary")
    Summary summary(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.summary(actor, id);
    }

    @GetMapping("/api/campaigns/{id}/execution")
    Execution execution(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.execution(actor, id, clock.instant());
    }

    @GetMapping("/api/campaigns/{id}/results")
    Page<OrganizationRepository.ResultView> results(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id,
                                                    @RequestParam(defaultValue = "0", name = "afterId") long afterId, @RequestParam(defaultValue = "100", name = "limit") int limit) {
        return repository.results(actor, id, afterId, limit);
    }

    @GetMapping("/api/results/{id}")
    OrganizationRepository.ResultView result(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.result(actor, id);
    }

    @GetMapping("/api/results/{id}/conversation")
    Page<Message> conversation(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.conversation(actor, id);
    }

    @GetMapping("/api/results/{id}/events")
    Page<Event> events(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.events(actor, id);
    }

    @GetMapping("/api/results/{id}/work")
    Page<Work> work(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return repository.work(actor, id, clock.instant());
    }
}

