package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import org.junit.jupiter.api.Test;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignValidationTest {
    private final Instant start = Instant.parse("2026-10-25T10:00:00Z");
    private final Organization organization = new Organization("a", "A");
    private final User manager = user(organization, "manager", UserRole.CYBERSECURITY_MANAGER);
    private final User analyst = user(organization, "analyst", UserRole.CYBERSECURITY_ANALYST);
    private final User employee = user(organization, "employee", UserRole.EMPLOYEE);
    private final CampaignSchedule schedule = new CampaignSchedule(start, start.plusSeconds(3600));
    private final PhishingTemplate template = new PhishingTemplate("T", "S", "Body", null, 1, manager);
    private final Campaign campaign = new Campaign("Original", template, manager, analyst, schedule, start);

    private User user(Organization org, String name, UserRole role) {
        return new User(org, name, "Test", name + "@example.invalid", "hash", role, start, AccountStatus.ACTIVE);
    }

    @Test void rejectsInvalidCreationDetails() {
        assertEquals("Campaign name is required", assertThrows(IllegalArgumentException.class,
                () -> new Campaign(" ", template, manager, analyst, schedule, start)).getMessage());
        assertEquals("Campaign cannot start before its creation", assertThrows(IllegalArgumentException.class,
                () -> new Campaign("Name", template, manager, analyst, schedule, start.plusSeconds(1))).getMessage());
        User otherAnalyst = user(new Organization("b", "B"), "other", UserRole.CYBERSECURITY_ANALYST);
        assertThrows(IllegalArgumentException.class,
                () -> new Campaign("Name", template, manager, otherAnalyst, schedule, start));
    }

    @Test void rejectsDuplicateForeignAndOutOfWindowTargetsWithoutAddingThem() {
        campaign.addTarget(employee, start);
        assertEquals("Employee is already assigned to this campaign", assertThrows(IllegalArgumentException.class,
                () -> campaign.addTarget(employee, start)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> campaign.addTarget(
                user(new Organization("b", "B"), "foreign", UserRole.EMPLOYEE), start));
        assertEquals("Target send time must be within the campaign dates", assertThrows(IllegalArgumentException.class,
                () -> campaign.addTarget(user(organization, "new", UserRole.EMPLOYEE), schedule.getEndsAt())).getMessage());
        assertEquals(1, campaign.getTargets().size());
    }

    @Test void invalidDraftReplacementLeavesDetailsAndTargetsUntouched() {
        CampaignResult original = campaign.addTarget(employee, start);
        CampaignSchedule replacement = new CampaignSchedule(start.plusSeconds(60), start.plusSeconds(7200));
        assertThrows(IllegalArgumentException.class, () -> campaign.updateDraft(
                "Changed", template, analyst, replacement, List.of(employee, employee)));
        assertEquals("Original", campaign.getName());
        assertSame(schedule, campaign.getSchedule());
        assertEquals(List.of(original), campaign.getTargets());
        assertEquals(start, original.getScheduledFor());
    }

    @Test void validDraftReplacementPreservesRetainedTargetIdentity() {
        CampaignResult retained = campaign.addTarget(employee, start);
        campaign.addTarget(user(organization, "removed", UserRole.EMPLOYEE), start);
        User added = user(organization, "added", UserRole.EMPLOYEE);
        CampaignSchedule replacement = new CampaignSchedule(start.plusSeconds(60), start.plusSeconds(7200));
        campaign.updateDraft("Changed", template, analyst, replacement, List.of(employee, added));
        assertEquals("Changed", campaign.getName());
        assertSame(replacement, campaign.getSchedule());
        assertSame(retained, campaign.getTargets().getFirst());
        assertEquals(replacement.getStartsAt(), retained.getScheduledFor());
        assertSame(added, campaign.getTargets().get(1).getTargetEmployee());
        assertSame(campaign, campaign.getTargets().get(1).getCampaign());
        assertEquals(2, campaign.getTargets().size());
    }

    @Test void lifecycleGuardsPreventInvalidTransitionsAndEdits() {
        assertThrows(IllegalStateException.class, campaign::start);
        assertThrows(IllegalStateException.class, campaign::pause);
        assertThrows(IllegalStateException.class, campaign::complete);
        assertEquals(CampaignStatus.DRAFT, campaign.getStatus());
        campaign.addTarget(employee, start);
        campaign.start();
        assertThrows(IllegalStateException.class, campaign::start);
        assertThrows(IllegalStateException.class, () -> campaign.updateDraft(
                "Changed", template, analyst, schedule, List.of(employee)));
        assertThrows(IllegalStateException.class, () -> campaign.addTarget(employee, start));
        campaign.pause();
        campaign.start();
        campaign.recordCompletion(schedule.getEndsAt().plusSeconds(1));
        assertEquals(CampaignStatus.COMPLETED, campaign.getStatus());
        assertEquals(schedule.getEndsAt(), campaign.getCompletedAt());
        assertEquals(CampaignCompletionReason.SCHEDULED_EXPIRY, campaign.getCompletionReason());
        assertThrows(IllegalStateException.class, campaign::start);
        assertThrows(IllegalStateException.class, campaign::complete);
    }
}
