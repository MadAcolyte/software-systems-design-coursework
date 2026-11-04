package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.WorkRecovery;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkRecoveryStore;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;

import java.time.Clock;

@RestController
public class WorkRecoveryController {
    private final WorkRecoveryStore store;
    private final Clock clock;

    public WorkRecoveryController(EntityManagerFactory factory, Clock clock) {
        store = new WorkRecoveryStore(new JpaUnitOfWork(factory));
        this.clock = clock;
    }

    @PostMapping("/api/results/{resultId}/ai-work/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    WorkRecovery.Retry ai(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("resultId") long resultId, @PathVariable("id") String id, @RequestBody WorkRecovery.Request request) {
        return store.retry(actor, resultId, id, true, request.reason(), clock.instant());
    }

    @PostMapping("/api/results/{resultId}/outbound-jobs/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    WorkRecovery.Retry delivery(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("resultId") long resultId, @PathVariable("id") String id, @RequestBody WorkRecovery.Request request) {
        return store.retry(actor, resultId, id, false, request.reason(), clock.instant());
    }
}
