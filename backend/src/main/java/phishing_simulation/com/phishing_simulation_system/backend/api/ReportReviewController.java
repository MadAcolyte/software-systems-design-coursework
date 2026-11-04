package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.api.ReportReview;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUnitOfWork;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.ReportReviewStore;
import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;

import java.util.List;

@RestController
public class ReportReviewController {
    private final ReportReviewStore store;

    public ReportReviewController(EntityManagerFactory factory) {
        store = new ReportReviewStore(new JpaUnitOfWork(factory));
    }

    @GetMapping("/api/reports/rejected")
    phishing_simulation.com.phishing_simulation_system.api.ResultHistory.Page<ReportReview> rejected(
            @RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @RequestParam(name = "campaignId", required = false) Long campaignId) {
        return store.rejected(actor, campaignId);
    }

    @GetMapping("/api/campaigns/{id}/reports")
    List<ReportReview> list(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @PathVariable("id") long id) {
        return store.list(actor, id);
    }
}
