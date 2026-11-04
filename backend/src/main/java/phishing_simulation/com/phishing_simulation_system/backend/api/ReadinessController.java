package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import phishing_simulation.com.phishing_simulation_system.backend.scheduling.PendingWorkScheduler;

import java.util.Map;

@RestController
public final class ReadinessController {
    private final EntityManagerFactory factory;
    private final ObjectProvider<PendingWorkScheduler> scheduler;

    public ReadinessController(EntityManagerFactory factory, ObjectProvider<PendingWorkScheduler> scheduler) {
        this.factory = factory;
        this.scheduler = scheduler;
    }

    @GetMapping("/ready")
    ResponseEntity<Map<String, String>> ready() {
        try (var em = factory.createEntityManager()) {
            em.createNativeQuery("select 1", Integer.class).getSingleResult();
            var worker = scheduler.getIfAvailable();
            if (worker == null)
                return ResponseEntity.ok(Map.of("status", "UP", "pid", Long.toString(ProcessHandle.current().pid())));
            String expiry = worker.expiryStatus().failure(), work = worker.workStatus().failure();
            return ResponseEntity.ok(Map.of("status", "UP", "pid", Long.toString(ProcessHandle.current().pid()), "expiry", expiry == null ? "HEALTHY" : expiry,
                    "work", work == null ? "HEALTHY" : work));
        } catch (RuntimeException failure) {
            return ResponseEntity.status(503).body(Map.of("status", "DOWN"));
        }
    }
}
