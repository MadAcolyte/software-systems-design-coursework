package phishing_simulation.com.phishing_simulation_system.infrastructure.jpa;

import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;

import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import phishing_simulation.com.phishing_simulation_system.api.ResultHistory.*;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.DurableWorkRepository.Scope;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.WorkSql.*;

class ResultsReadTest {
    GmailOutboundTest f;
    JpaResultsReadRepository reads;
    @BeforeEach void setup() { f=new GmailOutboundTest(); f.setup(); reads=new JpaResultsReadRepository(f.tx); }
    @AfterEach void close() { f.close(); }
    @Test void executionSnapshotAndInFlightProgressSurvivePauseWithoutInventingDelivery() {
        long campaign=f.scope.campaignId();
        var before=reads.execution(f.actor,campaign,f.clock.instant());
        assertTrue(before.snapshot()); assertTrue(before.canPause()); assertEquals(3,before.pending());
        f.tx.inTransaction(em -> {
            var c=em.find(Campaign.class,campaign);
            var t=c.getTemplate();
            t.updateDetails(t.getTitle(),"Changed after launch",t.getBodyHtml(),"http://localhost:8080");
            return null;
        });
        assertEquals(before.subject(),reads.execution(f.actor,campaign,f.clock.instant()).subject());
        f.gmail.afterSend=() -> {
            f.lifecycle.pause(campaign);
            var paused=reads.execution(f.actor,campaign,f.clock.instant());
            assertEquals(1,paused.sending()); assertEquals(2,paused.pending());
            assertFalse(paused.canPause()); assertTrue(paused.canResume()); assertFalse(paused.canComplete());
            assertEquals(0,reads.summary(f.actor,campaign).confirmedSent());
        };
        assertTrue(f.service().dispatch(f.scope,f.initial().id()));
        assertEquals(1,reads.summary(f.actor,campaign).confirmedSent());
        assertEquals(0,reads.execution(f.actor,campaign,f.clock.instant()).sending());
        assertTrue(reads.execution(f.actor,campaign,f.clock.instant()).canComplete());
        f.lifecycle.resume(campaign);
        f.tx.inTransaction(em -> { update(em,"update OutboundJob set state='UNCERTAIN' where organization_id=? and state='PENDING'",f.scope.organizationId()); return null; });
        assertFalse(reads.execution(f.actor,campaign,f.clock.instant()).canComplete());
        assertEquals(2,reads.summary(f.actor,campaign).deliveryUncertain());
        var end=f.orgs.read(f.scope.organizationId(),s -> s.campaign(campaign).orElseThrow().getSchedule().getEndsAt());
        f.lifecycle.pause(campaign);
        assertFalse(reads.execution(f.actor,campaign,end).canResume());
    }
    @Test void threeRecipientSummaryIncludesConversationOnlyExpiry() {
        var results=reads.results(f.actor,f.scope.campaignId(),0,100).items();
        for (var r:results) f.orgs.inTransaction(f.scope.organizationId(),s -> { s.lockResult(r.campaignId(),r.id()).markSent(f.clock.instant()); return null; });
        var observations=new SimulationObservationService(f.orgs,f.clock);
        var types=List.of(SimulationEventType.CLICKED,SimulationEventType.REPORTED,SimulationEventType.REPLIED);
        for (int i=0;i<3;i++) observations.record(f.scope.organizationId(),f.scope.campaignId(),results.get(i).id(),types.get(i),"fixture","event-"+i);
        Instant end=f.orgs.read(f.scope.organizationId(),s -> s.campaign(f.scope.campaignId()).orElseThrow().getSchedule().getEndsAt());
        for (var r:results) new ScheduledWorkStore(f.tx).expire(new Scope(f.scope.organizationId(),r.campaignId(),r.id()),end);
        var summary=reads.summary(f.actor,f.scope.campaignId());
        assertEquals(3,summary.targeted()); assertEquals(3,summary.confirmedSent());
        assertEquals(1,summary.failed()); assertEquals(1,summary.successfulDetection()); assertEquals(1,summary.noResponse());
        assertEquals(0,summary.undetermined()); assertEquals(0,summary.cancelled());
        assertEquals(0,summary.deliveryFailed()); // expiry suppression is not a delivery fault
        assertTrue(reads.events(f.actor,results.get(2).id()).items().stream().anyMatch(e -> e.kind().equals("CLOSURE") && e.reason().equals("SCHEDULED_EXPIRY")));
        assertEquals(results.get(1).id(),reads.results(f.actor,f.scope.campaignId(),results.getFirst().id(),1).items().getFirst().id());
        assertTrue(reads.results(f.actor,f.scope.campaignId(),0,1).truncated());
        assertThrows(IllegalArgumentException.class,() -> reads.results(f.actor,f.scope.campaignId(),0,101));
    }
    @Test void unsentTechnicalCancellationDoesNotBecomeEmployeeFailureAndCountsOverlap() {
        f.tx.inTransaction(em -> {
            update(em,"update OutboundJob set state='UNCERTAIN',last_error='access_token=SECRET' where id=?",f.initial().id());
            update(em,"insert into InboundWork(id,mailbox_id,gmail_id,sender_address,content,received_at,organization_id,simulation_id,stage,ai_status,updated_at) values('technical','mail','technical','employee@example.invalid','input',?,?,?, 'ACCEPTED','FAILED',?)",f.clock.instant(),f.scope.organizationId(),f.scope.simulationId(),f.clock.instant());
            return null;
        });
        var end=f.orgs.read(f.scope.organizationId(),s -> s.campaign(f.scope.campaignId()).orElseThrow().getSchedule().getEndsAt());
        new ScheduledWorkStore(f.tx).expire(f.scope,end);
        var summary=reads.summary(f.actor,f.scope.campaignId());
        assertEquals(0,summary.failed()); assertEquals(0,summary.noResponse()); assertEquals(0,summary.confirmedSent());
        assertEquals(1,summary.cancelled()); assertEquals(1,summary.deliveryUncertain()); assertEquals(1,summary.aiFailed());
        var work=reads.work(f.actor,f.scope.simulationId(),end).items().getFirst();
        assertFalse(work.retry().eligible()); assertEquals("RESULT_CLOSED",work.retry().reason()); assertFalse(work.toString().contains("SECRET"));
    }
    @Test void retryEligibilityMatchesMutationAndSafeErrorsHideProviderDetails() {
        f.tx.inTransaction(em -> { update(em,"update OutboundJob set state='FAILED',confirmed_failure=true,mime_base64='persisted',last_error='OAuth SECRET' where id=?",f.initial().id()); return null; });
        var work=reads.work(f.actor,f.scope.simulationId(),f.clock.instant()).items().getFirst();
        assertTrue(work.retry().eligible()); assertEquals("DELIVERY_PROBLEM",work.error());
        new WorkRecoveryStore(f.tx).retry(f.actor,f.scope.simulationId(),work.id(),false,"Restored provider",f.clock.instant());
        var queued=reads.work(f.actor,f.scope.simulationId(),f.clock.instant()).items().getFirst();
        assertFalse(queued.retry().eligible()); assertEquals("DELIVERY_NOT_CONFIRMED_FAILED",queued.retry().reason());
        assertThrows(IllegalStateException.class,() -> new WorkRecoveryStore(f.tx).retry(f.actor,f.scope.simulationId(),work.id(),false,"Repeat",f.clock.instant()));
    }
    @Test void boundedEqualTimeEventsReadFromFreshPersistenceContext() {
        f.tx.inTransaction(em -> {
            for (int i=1;i<=501;i++) update(em,"insert into WorkTechnicalEvent(organization_id,simulation_id,sequence_number,registered_at,state,reference_id,reason) values(?,?,?,?,?,?,?)",f.scope.organizationId(),f.scope.simulationId(),i,f.clock.instant(),"AI_FAILED","ref","OAuth SECRET");
            return null;
        });
        var history=reads.events(f.actor,f.scope.simulationId());
        assertEquals(500,history.items().size()); assertTrue(history.truncated());
        assertEquals(1,history.items().getFirst().sequence()); assertEquals(500,history.items().getLast().sequence());
        assertFalse(history.toString().contains("SECRET"));
        assertEquals(history,new JpaResultsReadRepository(new JpaUnitOfWork(f.db.factory)).events(f.actor,f.scope.simulationId()));
    }
}
