package phishing_simulation.com.phishing_simulation_system.desktop.assignedsimulations;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Summary;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AssignedSimulationsPresentationTest {
    @Test
    void campaignDetailsIncludeCompletionOnlyWhenPresent() {
        CampaignDto draft = campaign("DRAFT", null, null);
        String draftDetails = AssignedSimulationsPresentation.campaignDetails(draft);
        assertTrue(draftDetails.startsWith("Awareness | DRAFT | 2 participants\n"));
        assertEquals(2, draftDetails.lines().count());
        assertFalse(draftDetails.contains("null"));

        CampaignDto completed = campaign("COMPLETED", "2026-10-22T10:00:00Z", "ADMINISTRATIVE_COMPLETION");
        String completedDetails = AssignedSimulationsPresentation.campaignDetails(completed);
        assertEquals(3, completedDetails.lines().count());
        assertTrue(completedDetails.contains("\nADMINISTRATIVE_COMPLETION at 2026-10-22 13:00:00 "));
    }

    @Test
    void timestampsPreserveVilniusOffsetAndMissingValueDisplay() {
        assertEquals("—", AssignedSimulationsPresentation.time(null));
        assertTrue(AssignedSimulationsPresentation.time("2026-10-22T06:00:00Z")
                .startsWith("2026-10-22 09:00:00 "));
        assertTrue(AssignedSimulationsPresentation.time("2026-01-22T06:00:00Z")
                .startsWith("2026-01-22 08:00:00 "));
    }

    @Test
    void snapshotDistinguishesDraftAndRecordedContent() {
        String draft = AssignedSimulationsPresentation.templateSnapshot(execution(false));
        String recorded = AssignedSimulationsPresentation.templateSnapshot(execution(true));
        assertTrue(draft.startsWith("Draft template preview (snapshot created on start)\n"));
        assertTrue(recorded.startsWith("Recorded template snapshot\n"));
        for (String text : List.of(draft, recorded)) {
            assertTrue(text.contains("\nSubject: Subject\nScenario: Scenario\nPersona: Persona"));
        }
    }

    @Test
    void deliverySummaryKeepsDeliveryAndOutcomeCountsSeparate() {
        Summary summary = new Summary(10, 6, 4, 2, 1, 1, 2, 3, 1, 2);
        String text = AssignedSimulationsPresentation.deliverySummary(execution(true), summary);
        assertEquals(List.of(
                "Confirmed initial sends: 6 / 10",
                "Pending delivery jobs: 9 | In flight: 10",
                "Participants with delivery failure: 3 | Uncertain delivery: 1 | AI failure: 2",
                "Unresolved: 4 | Failed: 2 | Detected: 1 | No response: 1 | Cancelled: 2"
        ), text.lines().toList());
    }

    @Test
    void errorMessagesPreserveRecoveryAdviceAndOptionalReference() {
        assertEquals("Request failed. Refresh to try again.",
                AssignedSimulationsPresentation.errorMessage(new IllegalStateException("Internal detail")));
        assertEquals("Conflict Refresh server state before another command.",
                AssignedSimulationsPresentation.errorMessage(new ApiException(409, "CONFLICT", "Conflict", Map.of(), null)));
        assertEquals("Forbidden Reference: ref-123 Refresh server state before another command.",
                AssignedSimulationsPresentation.errorMessage(new ApiException(403, "FORBIDDEN", "Forbidden", Map.of(), "ref-123")));
    }

    private static CampaignDto campaign(String status, String completedAt, String completionReason) {
        return new CampaignDto(1, "Awareness", status, 2, 3, 4,
                "2026-10-22T06:00:00Z", "2026-10-22T14:00:00Z", "2026-10-21T00:00:00Z",
                List.of(5L, 6L), completedAt, completionReason);
    }

    private static ExecutionDto execution(boolean snapshot) {
        return new ExecutionDto("Subject", "Scenario", "Persona", snapshot, 9, 10, false, false, false, false);
    }
}
