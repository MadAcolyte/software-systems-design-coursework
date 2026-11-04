package phishing_simulation.com.phishing_simulation_system.backend.api;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.repository.OrganizationRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.*;
import phishing_simulation.com.phishing_simulation_system.service.campaign.SimulationObservationService;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.net.http.HttpResponse;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static phishing_simulation.com.phishing_simulation_system.backend.api.SessionHttpTest.*;

class PublicClickHttpTest {
    private static final Instant NOW = TwoOrganizationFixture.NOW.plusSeconds(60);
    private JpaUnitOfWork work;
    private OrganizationRepository repository;
    private long org, campaign, result, foreign;
    private String token, foreignToken;

    @BeforeAll static void startServer() { SessionHttpTest.start(); }
    @AfterAll static void stopServer() { SessionHttpTest.close(); }
    @BeforeEach void setup() {
        work = new JpaUnitOfWork(data.factory);
        repository = new JpaOrganizationRepository(work);
        for (String code : List.of("a", "b")) {
            work.inTransaction(em -> {
                Campaign seed = em.createQuery("from Campaign c where c.organization.code=:code order by c.id", Campaign.class)
                        .setParameter("code", code).getResultList().getFirst();
                Campaign c = new Campaign("Private campaign " + UUID.randomUUID(), seed.getTemplate(), seed.getManager(),
                        seed.getAnalyst(), new CampaignSchedule(NOW.minusSeconds(60), NOW.plusSeconds(60)), NOW.minusSeconds(120));
                c.addTarget(seed.getTargets().getFirst().getTargetEmployee(), NOW.minusSeconds(60));
                c.setStatus(CampaignStatus.ACTIVE);
                em.persist(c); em.flush();
                CampaignResult r = c.getTargets().getFirst(); r.markSent(NOW.minusSeconds(30));
                if (code.equals("a")) { org = c.getOrganization().getId(); campaign = c.getId(); result = r.getId(); token = r.getTrackingToken(); }
                else { foreign = r.getId(); foreignToken = r.getTrackingToken(); }
                return null;
            });
        }
    }
    private HttpResponse<String> click(String value) throws Exception {
        return new Client().call("GET", "/t/" + value, null, null);
    }
    private OrganizationRepository.ResultView result() {
        return repository.read(org, s -> s.result(campaign, result).orElseThrow());
    }
    private List<OrganizationRepository.EventView> events() {
        return repository.read(org, s -> s.events(campaign, result));
    }
    private void safe(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("text/html"));
        assertEquals("no-referrer", response.headers().firstValue("Referrer-Policy").orElseThrow());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(response.headers().firstValue("Content-Security-Policy").orElseThrow().contains("default-src 'none'"));
        assertTrue(response.headers().allValues("Set-Cookie").isEmpty());
        for (String secret : List.of(token, foreignToken, "Private campaign", "example.invalid", "passwordHash",
                "trackingToken", "organizationId", "resultId", "conversation", "<form", "<script", "href=", "src="))
            assertFalse(response.body().contains(secret), secret);
        assertTrue(response.body().contains("<html lang=\"en\">"));
        assertTrue(response.body().matches("(?s).*<main(?:\\s[^>]*)?>.*"), "Expected a main content element");
    }

    @Test void firstClickAndRefreshRetainEvidenceWithOnlyOneTransition() throws Exception {
        var first = click(token); safe(first, 200);
        assertTrue(first.body().contains("authorized phishing simulation"));
        assertEquals(SimulationOutcome.FAILED, result().outcome());
        assertEquals(NOW, result().completedAt());
        assertEquals(first.body(), click(token).body());
        assertEquals(List.of(EventReason.FIRST_ACTION, EventReason.TERMINAL_OUTCOME), events().stream().map(OrganizationRepository.EventView::reason).toList());
        assertEquals(List.of(1L, 2L), events().stream().map(OrganizationRepository.EventView::sequence).toList());
        assertEquals(SimulationOutcome.FAILED, result().outcome());
        assertEquals(NOW, result().completedAt());
    }
    @Test void pausedSentSimulationAcceptsClick() throws Exception {
        work.inTransaction(em -> { em.find(Campaign.class, campaign).setStatus(CampaignStatus.PAUSED); return null; });
        safe(click(token), 200);
        assertEquals(SimulationOutcome.FAILED, result().outcome());
    }
    @Test void unsentSimulationRetainsIgnoredObservation() throws Exception {
        work.inTransaction(em -> {
            em.createQuery("update CampaignResult r set r.sentAt=null, r.state=:state where r.id=:id")
                    .setParameter("state", SimulationState.PENDING).setParameter("id", result).executeUpdate(); return null;
        });
        safe(click(token), 200);
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
        assertEquals(EventReason.DELIVERY_NOT_CONFIRMED, events().getFirst().reason());
    }
    @ParameterizedTest @ValueSource(booleans = {false, true})
    void priorReportWinsAndClickRemainsEvidence(boolean expired) throws Exception {
        if (expired) work.inTransaction(em -> {
            em.find(Campaign.class, campaign).setSchedule(new CampaignSchedule(NOW.minusSeconds(60), NOW)); return null;
        });
        new SimulationObservationService(repository, Clock.fixed(NOW.minusSeconds(1), ZoneOffset.UTC))
                .record(org, campaign, result, SimulationEventType.REPORTED, "validated-report", "one");
        safe(click(token), 200);
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, result().outcome());
        assertEquals(NOW.minusSeconds(1), result().completedAt());
        assertEquals(expired ? EventReason.EXPIRED : EventReason.TERMINAL_OUTCOME, events().getLast().reason());
    }
    @ParameterizedTest @ValueSource(longs = {-1, 0, 1})
    void expiryBoundaryUsesServerTime(long endOffset) throws Exception {
        Instant end = NOW.plusSeconds(endOffset);
        work.inTransaction(em -> {
            em.find(Campaign.class, campaign).setSchedule(new CampaignSchedule(NOW.minusSeconds(60), end)); return null;
        });
        safe(click(token), 200);
        assertEquals(endOffset > 0 ? SimulationOutcome.FAILED : SimulationOutcome.NO_RESPONSE, result().outcome());
        assertEquals(endOffset > 0 ? NOW : end, result().completedAt());
        assertEquals(endOffset > 0 ? EventDisposition.ACCEPTED : EventDisposition.LATE, events().getFirst().disposition());
    }
    @Test void invalidTokensAreGenericAndDoNotWrite() throws Exception {
        var before = TwoOrganizationFixture.snapshot(data.factory);
        String page = null;
        for (String invalid : List.of("invalid", UUID.randomUUID().toString(), token.toUpperCase(Locale.ROOT), "'OR'1'='1")) {
            var response = click(invalid); safe(response, 404);
            if (page == null) page = response.body(); else assertEquals(page, response.body());
        }
        assertEquals(before, TwoOrganizationFixture.snapshot(data.factory));
    }
    @Test void tokenAloneControlsOwnershipDespiteForgedIdsAndSession() throws Exception {
        Client client = new Client(); client.login("a", "manager");
        var before = result();
        var response = client.call("GET", "/t/" + foreignToken + "?organizationId=" + org + "&resultId=" + result,
                null, null, "X-Organization-Id", Long.toString(org));
        safe(response, 200);
        assertEquals(before, result()); assertTrue(events().isEmpty());
        assertEquals(SimulationOutcome.FAILED, work.read(em -> em.find(CampaignResult.class, foreign).getOutcome()));
    }
    @Test void headDoesNotRegisterClick() throws Exception {
        assertEquals(405, new Client().call("HEAD", "/t/" + token, null, null).statusCode());
        assertTrue(events().isEmpty());
        assertEquals(SimulationOutcome.UNDETERMINED, result().outcome());
    }
}
