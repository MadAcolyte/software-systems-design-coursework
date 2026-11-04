package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class AssignmentPresentationTest {
    @Test void filteringUsesChoiceLabelsAndSupportsUnavailableIdsWithoutJavaFx() {
        var campaign = new CampaignDto(1, "Awareness", "DRAFT", 2, 3, 4,
                "2030-07-10T06:00:00Z", "2030-07-10T14:00:00Z", null, List.of(5L), null, null);
        var template = new Template(2, "Payroll", "Subject", 1, "Scenario", "Persona");
        var analyst = new User(4, "Analyst Name", "a@b.invalid", "CYBERSECURITY_ANALYST");
        assertEquals(List.of(campaign), AssignmentPresentation.filter(List.of(campaign),
                " PAYROLL ", "DRAFT", Map.of(2L, template), Map.of(4L, analyst)));
        assertTrue(AssignmentPresentation.filter(List.of(campaign), "", "ACTIVE", Map.of(), Map.of()).isEmpty());
        assertEquals(List.of(campaign), AssignmentPresentation.filter(List.of(campaign),
                "analyst #4", AssignmentPresentation.ALL_STATUSES, Map.of(), Map.of()));
        assertEquals("2030-07-10 09:00 - 2030-07-10 17:00", AssignmentPresentation.schedule(campaign));
    }

    @Test void formMappingPreservesUnavailableParticipantIdsAndConvertsUtc() {
        var input = AssignmentPresentation.input("Draft", null, null,
                LocalDate.of(2030, 7, 10), "09:00", LocalDate.of(2030, 7, 10), "17:00", List.of(9L));
        assertEquals("2030-07-10T06:00:00Z", input.startsAt());
        assertEquals(List.of(9L), input.employeeIds());
        assertNull(input.templateId());
        assertNull(input.analystId());
    }
}
