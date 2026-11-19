package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.PermissionDeniedException;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
    private final PhishingTemplate template = new PhishingTemplate(
            1L, "Template", null, null, null, null, null, null, null, manager);

    @Test
    void creationAlwaysProducesDraftAndProtectsTargetList() {
        var targets = new ArrayList<User>();
        targets.add(analyst);
        var campaign = new Campaign(1L, "Campaign", template, manager, analyst, targets);
        targets.clear();
        assertEquals(CampaignStatus.DRAFT, campaign.getStatus());
        assertNull(campaign.getCompletedAt());
        assertNotNull(campaign.getCreatedAt());
        assertSame(manager, campaign.getCreatedBy());
        assertEquals(List.of(analyst), campaign.getTargets());
        assertThrows(UnsupportedOperationException.class, () -> campaign.getTargets().clear());
        assertThrows(PermissionDeniedException.class,
                () -> new Campaign(2L, "Invalid", template, analyst, analyst, List.of()));
    }

    @Test
    void anyManagerInSameOrganizationCanUpdateDraft() {
        var campaign = campaign();
        var colleague = user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(1L));
        campaign.update(colleague, "Updated", template, analyst, List.of());
        assertEquals("Updated", campaign.getName());
    }

    @Test
    void rejectsMixedOrganizationTargetsBeforeChangingAnyDraftFields() {
        var original = new Campaign("Original", template, manager, analyst, List.of(analyst, analyst));
        var foreign = user(5L, UserRole.EMPLOYEE, new Organization(2L));
        assertThrows(PermissionDeniedException.class,
                () -> original.update(manager, "Changed", template, analyst, List.of(analyst, foreign)));
        assertEquals("Original", original.getName());
        assertEquals(List.of(analyst, analyst), original.getTargets());
    }

    @Test
    void foreignManagersAndNonManagersCannotManageCampaign() {
        var campaign = campaign();
        for (User actor : List.of(analyst, user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(2L)))) {
            assertThrows(PermissionDeniedException.class,
                    () -> campaign.update(actor, "Forbidden", template, analyst, List.of()));
        }
        assertEquals("Campaign", campaign.getName());
    }

    @Test
    void onlyAssignedAnalystCanOperateEvenWhenUserIsLoadedAgain() {
        var campaign = campaign();
        for (User actor : List.of(manager, user(3L, UserRole.CYBERSECURITY_ANALYST, organization),
                user(2L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L)))) {
            assertThrows(PermissionDeniedException.class, () -> campaign.start(actor));
            assertThrows(PermissionDeniedException.class, () -> campaign.pause(actor));
            assertThrows(PermissionDeniedException.class, () -> campaign.complete(actor));
        }
        campaign.start(user(2L, UserRole.CYBERSECURITY_ANALYST, organization));
        assertEquals(CampaignStatus.ACTIVE, campaign.getStatus());
    }

    @Test
    void lifecycleSupportsResumeAndCompletionFromActiveOrPaused() {
        for (boolean pauseBeforeCompletion : List.of(false, true)) {
            var campaign = campaign();
            assertThrows(ConflictException.class, () -> campaign.pause(analyst));
            assertThrows(ConflictException.class, () -> campaign.complete(analyst));
            campaign.start(analyst);
            assertThrows(ConflictException.class, () -> campaign.start(analyst));
            campaign.pause(analyst);
            assertThrows(ConflictException.class, () -> campaign.pause(analyst));
            campaign.start(analyst);
            if (pauseBeforeCompletion) campaign.pause(analyst);
            campaign.complete(analyst);
            assertEquals(CampaignStatus.COMPLETED, campaign.getStatus());
            assertNotNull(campaign.getCompletedAt());
            assertThrows(ConflictException.class, () -> campaign.start(analyst));
            assertThrows(ConflictException.class, () -> campaign.pause(analyst));
            assertThrows(ConflictException.class, () -> campaign.complete(analyst));
            assertThrows(ConflictException.class,
                    () -> campaign.update(manager, "Changed", template, analyst, List.of()));
        }
    }

    @Test
    void activeAndPausedCampaignsCannotBeEdited() {
        var campaign = campaign();
        campaign.start(analyst);
        for (int i = 0; i < 2; i++) {
            assertThrows(ConflictException.class,
                    () -> campaign.update(manager, "Changed", template, analyst, List.of()));
            if (i == 0) campaign.pause(analyst);
        }
    }

    @Test
    void invalidAssignmentDoesNotPartiallyUpdateDraft() {
        var campaign = campaign();
        var foreignAnalyst = user(4L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L));
        assertThrows(PermissionDeniedException.class,
                () -> campaign.update(manager, "Changed", template, foreignAnalyst, List.of()));
        assertEquals("Campaign", campaign.getName());
        assertSame(analyst, campaign.getAnalyst());
    }

    private Campaign campaign() {
        return new Campaign(1L, "Campaign", template, manager, analyst, List.of());
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "email", "hash", null, null, role, organization);
    }
}
