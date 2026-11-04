package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.extension.ExtendWith(phishing_simulation.com.phishing_simulation_system.support.ConsoleTestReporter.class)
class CampaignResultRulesTest {
    private final Instant start = Instant.parse("2026-10-25T10:00:00Z");
    private final Instant end = start.plusSeconds(3600);
    private final Organization org = new Organization("a", "A");
    private final User manager = user("manager", UserRole.CYBERSECURITY_MANAGER);
    private final Campaign campaign = new Campaign("Rules", new PhishingTemplate("T", "S", "Body", null, 1, manager),
            manager, user("analyst", UserRole.CYBERSECURITY_ANALYST), new CampaignSchedule(start, end), start.minusSeconds(60));
    private CampaignResult result;

    private User user(String name, UserRole role) {
        return new User(org, name, "Test", name + "@example.invalid", "hash", role, start.minusSeconds(60), AccountStatus.ACTIVE);
    }

    private Instant at(Instant time) {
        return Clock.fixed(time, ZoneOffset.UTC).instant();
    }

    @BeforeEach
    void setup() {
        result = campaign.addTarget(user("employee", UserRole.EMPLOYEE), start);
        campaign.start();
        result.markSent(at(start));
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Laiško atidarymas, bendravimas su DI ir duomenų pateikimas savaime nenustato galutinio simuliacijos rezultato")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void observationsDoNotDecideOutcome() {
        result.recordOpened(at(start));
        result.recordAiEngaged(at(start.plusSeconds(1)));
        result.recordDataSubmitted(at(start.plusSeconds(2)));
        assertEquals(SimulationOutcome.UNDETERMINED, result.getOutcome());
        assertEquals(SimulationState.SENT, result.getState());
        assertNull(result.getCompletedAt());
        assertEquals(start, result.getOpenedAt());
        assertEquals(start.plusSeconds(1), result.getAiEngagedAt());
    }

    @ParameterizedTest
    @EnumSource(value = SimulationEventType.class, names = {"CLICKED", "REPORTED"})
    @org.junit.jupiter.api.DisplayName("Pirmas paspaudimas arba pranešimas apie sukčiavimą nulemia rezultatą, net kai abu įvyksta tuo pačiu laiku")
    @org.junit.jupiter.api.Tag("KONFLIKTINIS")
    void firstActionWinsIncludingEqualInstants(SimulationEventType first) {
        result.observe(first, at(start));
        var expected = result.getOutcome();
        result.observe(first == SimulationEventType.CLICKED ? SimulationEventType.REPORTED : SimulationEventType.CLICKED, at(start));
        result.recordAiEngaged(at(start.plusSeconds(1)));
        result.recordOpened(at(start.plusSeconds(1)));
        result.close(at(end));
        assertEquals(expected, result.getOutcome());
        assertEquals(start, result.getCompletedAt());
        assertNotNull(result.getClickedAt());
        assertNotNull(result.getReportedAt());
    }

    @ParameterizedTest
    @EnumSource(value = SimulationEventType.class, names = {"CLICKED", "REPORTED"})
    @org.junit.jupiter.api.DisplayName("Sustabdytoje kampanijoje iki termino vis dar priimamas paspaudimas arba pranešimas apie sukčiavimą")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void pausedCampaignStillAcceptsActions(SimulationEventType type) {
        campaign.pause();
        assertEquals(EventReason.FIRST_ACTION, result.observe(type, at(end.minusNanos(1))).reason());
    }

    @ParameterizedTest
    @EnumSource(SimulationEventType.class)
    @org.junit.jupiter.api.DisplayName("Įvykis tiksliai termino pabaigoje laikomas pavėluotu ir nustato rezultatą „neatsakyta“ be foninio darbuotojo")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void exactExpiryIsLateAndFinalizesWithoutWorker(SimulationEventType type) {
        assertEquals(EventDisposition.LATE, result.observe(type, at(end)).disposition());
        assertEquals(SimulationOutcome.NO_RESPONSE, result.getOutcome());
        assertEquals(end, result.getCompletedAt());
        result.observe(SimulationEventType.REPORTED, at(end.plusSeconds(1)));
        assertEquals(SimulationOutcome.NO_RESPONSE, result.getOutcome());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Vien bendravus su DI ir nepaspaudus ar nepranešus, pasibaigus terminui nustatomas rezultatas „neatsakyta“")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void observationOnlyExpiresToNonresponse() {
        result.recordAiEngaged(at(start.plusSeconds(1)));
        result.expire(at(end.plusSeconds(30)));
        assertEquals(SimulationOutcome.NO_RESPONSE, result.getOutcome());
        assertEquals(end, result.getCompletedAt());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Ankstyvas užbaigimas atšaukia nebaigtą simuliaciją be įvertinimo; vėlesnis paspaudimas rezultato nekeičia")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void earlyCompletionCancelsUnresolved() {
        result.close(at(start.plusSeconds(1)));
        assertEquals(SimulationState.CANCELLED, result.getState());
        assertEquals("ADMINISTRATIVE_COMPLETION", result.getClosureReason());
        assertEquals(SimulationOutcome.UNDETERMINED, result.getOutcome());
        assertEquals(EventReason.CANCELLED, result.observe(SimulationEventType.CLICKED, at(start.plusSeconds(2))).reason());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Pakartotinis pranešimas ir pavėluotas paspaudimas nepakeičia jau užfiksuoto sėkmingo sukčiavimo atpažinimo")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void repeatedAndLateActionsNeverChangeTerminalOutcome() {
        result.recordReported(at(start));
        result.recordReported(at(start.plusSeconds(1)));
        result.recordClicked(at(end.plusSeconds(1)));
        assertEquals(SimulationOutcome.SUCCESSFUL_DETECTION, result.getOutcome());
        assertEquals(start, result.getReportedAt());
        assertNull(result.getClickedAt());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Paspaudimas prieš kampanijos pradžią nenustato rezultato")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void beforeStartCannotWin() {
        assertEquals(EventReason.BEFORE_START, result.observe(SimulationEventType.CLICKED, at(start.minusNanos(1))).reason());
        assertEquals(SimulationOutcome.UNDETERMINED, result.getOutcome());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Neišsiųsta simuliacija termino pabaigoje atšaukiama nevertinant darbuotojo")
    @org.junit.jupiter.api.Tag("RIBINIS")
    void unsentExpiryCancelsWithoutEmployeeOutcome() {
        Campaign other = new Campaign("Unsent", campaign.getTemplate(), manager, campaign.getAnalyst(),
                campaign.getSchedule(), campaign.getCreatedAt());
        var unsent = other.addTarget(user("other", UserRole.EMPLOYEE), start);
        assertEquals(EventReason.DELIVERY_NOT_CONFIRMED, unsent.observe(SimulationEventType.CLICKED, at(start)).reason());
        unsent.expire(at(end));
        assertEquals(SimulationState.CANCELLED, unsent.getState());
        assertEquals(SimulationOutcome.UNDETERMINED, unsent.getOutcome());
        assertEquals("UNSENT_AT_EXPIRY", unsent.getClosureReason());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Pakartotinis išsiuntimo pažymėjimas nekeičia pradinio išsiuntimo ir paskutinio įvykio laiko")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void sendValidationKeepsRepeatedMarkSentIdempotent() {
        assertEquals("Simulation has already been sent", assertThrows(IllegalStateException.class,
                () -> result.requireReadyToSend(start.plusSeconds(1))).getMessage());
        result.markSent(start.plusSeconds(1));
        assertEquals(start, result.getSentAt());
        assertEquals(start, result.getLastObservedAt());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Siuntimas atmetamas neaktyvioje kampanijoje, per anksti arba pasibaigus terminui; tinkamu laiku leidžiamas")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void sendValidationRejectsInactiveEarlyAndExpiredDelivery() {
        Campaign other = new Campaign("Delivery", campaign.getTemplate(), manager, campaign.getAnalyst(),
                campaign.getSchedule(), campaign.getCreatedAt());
        var pending = other.addTarget(user("pending", UserRole.EMPLOYEE), start.plusSeconds(60));
        assertThrows(IllegalStateException.class, () -> pending.requireReadyToSend(start));
        other.start();
        assertEquals("Cannot send before campaign creation or scheduled time", assertThrows(IllegalArgumentException.class,
                () -> pending.markSent(start)).getMessage());
        assertEquals("Send time is outside the campaign dates", assertThrows(IllegalArgumentException.class,
                () -> pending.markSent(end)).getMessage());
        assertNull(pending.getSentAt());
        assertEquals(SimulationState.PENDING, pending.getState());
        pending.markSent(start.plusSeconds(60));
        assertEquals(SimulationState.SENT, pending.getState());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Ankstesniu laiku už jau įrašytą įvykį pateiktas paspaudimas atmetamas nekeičiant rezultato")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void outOfOrderObservationDoesNotChangeActivityOrOutcome() {
        result.recordOpened(start.plusSeconds(10));
        assertEquals("Use monotonically ordered backend observation times", assertThrows(IllegalArgumentException.class,
                () -> result.recordClicked(start.plusSeconds(5))).getMessage());
        assertNull(result.getClickedAt());
        assertEquals(start.plusSeconds(10), result.getLastObservedAt());
        assertEquals(SimulationOutcome.UNDETERMINED, result.getOutcome());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Užbaigimo laikas prieš paskutinį įvykį atmetamas; simuliacija lieka neužbaigta")
    @org.junit.jupiter.api.Tag("KLAIDOS")
    void closureBeforeRecordedActivityLeavesSimulationRunning() {
        result.recordOpened(start.plusSeconds(10));
        assertEquals("Closure precedes recorded simulation activity", assertThrows(IllegalArgumentException.class,
                () -> result.close(start.plusSeconds(5))).getMessage());
        assertNull(result.getCompletedAt());
        assertEquals(SimulationState.SENT, result.getState());
        assertEquals(SimulationOutcome.UNDETERMINED, result.getOutcome());
    }

    @Test
    @org.junit.jupiter.api.DisplayName("Jau užbaigta kampanija ignoruoja naują paspaudimą, net jei suplanuotas terminas dar nesibaigė")
    @org.junit.jupiter.api.Tag("ĮPRASTAS")
    void completedCampaignIgnoresNewObservationsBeforeExpiry() {
        campaign.complete();
        assertEquals(new CampaignResult.Decision(EventDisposition.IGNORED, EventReason.CAMPAIGN_NOT_RUNNING),
                result.observe(SimulationEventType.CLICKED, start.plusSeconds(1)));
        assertNull(result.getClickedAt());
        assertEquals(start, result.getLastObservedAt());
    }

}
