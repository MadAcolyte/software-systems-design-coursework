package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.Test;
import java.util.List;
import phishing_simulation.com.phishing_simulation_system.ai.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.SimulationEventType;
import static org.junit.jupiter.api.Assertions.*;

class ResultsEvidenceTest {
    @Test void employeeRejectedAcceptedAndSentEvidenceSurvivesNewReader() {
        var ai=new AiOrchestrationTest(); ai.setup();
        try {
            var f=ai.f;
            var reads=new JpaResultsReadRepository(f.tx);
            var input=ai.input("history-input");
            var invalid=new ValidatedAiClient(request -> "<html>Rejected</html>",(request,candidate) -> new AiReviewer.Review(true,true,true,"approved"),"fake",f.clock);
            assertFalse(ai.run(ai.worker(invalid),input));
            var failed=reads.work(f.actor,f.scope.simulationId(),f.clock.instant()).items().stream().filter(w -> w.kind().equals("AI")).findFirst().orElseThrow();
            assertTrue(failed.retry().eligible());
            new WorkRecoveryStore(f.tx).retry(f.actor,f.scope.simulationId(),input.id(),true,"Validated recovery",f.clock.instant());
            assertTrue(ai.run(ai.worker(ai.valid(() -> {})),input));
            var history=reads.conversation(f.actor,f.scope.simulationId());
            assertEquals(1,history.items().stream().filter(m -> m.kind().equals("EMPLOYEE")).count());
            assertEquals(2,history.items().stream().filter(m -> m.kind().equals("AI_ATTEMPT")).count());
            assertEquals(List.of("DETERMINISTIC_REJECTED","ACCEPTED"),history.items().stream().filter(m -> m.kind().equals("AI_ATTEMPT")).map(m -> m.state()).toList());
            assertTrue(history.items().stream().anyMatch(m -> m.direction().equals("CANDIDATE") && m.state().equals("DETERMINISTIC_REJECTED") && m.sentAt()==null));
            assertTrue(history.items().stream().anyMatch(m -> m.direction().equals("CANDIDATE") && m.state().equals("ACCEPTED") && m.sentAt()==null));
            assertTrue(history.items().stream().anyMatch(m -> m.kind().equals("AI_REPLY") && m.state().equals("SENT") && m.sentAt()!=null));
            assertTrue(history.items().stream().anyMatch(m -> m.kind().equals("EMPLOYEE") && m.receivedAt()!=null && m.createdAt()!=null));
            var events=reads.events(f.actor,f.scope.simulationId()).items();
            assertEquals(events.stream().map(e -> e.sequence()).sorted().toList(),events.stream().map(e -> e.sequence()).toList());
            assertEquals(history,new JpaResultsReadRepository(new JpaUnitOfWork(f.db.factory)).conversation(f.actor,f.scope.simulationId()));
        } finally { ai.close(); }
    }
    @Test void rejectedReviewIncludesOnlyAttributedOpposingReports() {
        var reports=new ReportIngestionTest(); reports.setup();
        try {
            var f=reports.f;
            new SimulationObservationService(f.orgs,f.clock).record(f.scope.organizationId(),f.scope.campaignId(),f.scope.simulationId(),SimulationEventType.CLICKED,"test","click");
            reports.valid("opposing",f.initial().observedMessageId());
            reports.receive("quarantine",ReportIngestionTest.mime("other@unknown.invalid",ReportIngestionTest.embedded("<unknown@invalid>")));
            reports.reports.processMailbox(ReportIngestionTest.REPORTER);
            var store=new ReportReviewStore(f.tx);
            var review=store.rejected(f.actor,null);
            assertEquals(1,review.items().size());
            assertEquals("TERMINAL_OUTCOME",review.items().getFirst().reason());
            assertEquals(review,store.rejected(f.actor,f.scope.campaignId()));
            long org=f.tx.read(em -> em.createQuery("select o.id from Organization o where code='b'",Long.class).getSingleResult());
            var foreign=f.orgs.read(org,s -> ActorContext.from(s.findByOrganizationAndEmail("analyst@b.example.invalid").orElseThrow()));
            assertEquals(List.of(),store.rejected(foreign,null).items());
            assertThrows(ResourceNotFoundException.class,() -> store.rejected(foreign,f.scope.campaignId()));
            assertEquals(1,store.unassignedCount());
        } finally { reports.close(); }
    }
}
