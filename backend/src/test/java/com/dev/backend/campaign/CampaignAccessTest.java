package com.dev.backend.campaign;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.PermissionDeniedException;
import com.dev.backend.organization.Organization;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CampaignAccessTest {
    private final Organization organization = new Organization(1L);
    private final User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
    private final User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);

    @Test
    void anyOrganizationManagerCanReadInEveryStatus() {
        var campaign = campaign();
        var colleague = user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(1L));
        CampaignAccess.requireCanRead(campaign, colleague);
        campaign.start(analyst);
        CampaignAccess.requireCanRead(campaign, colleague);
        campaign.pause(analyst);
        CampaignAccess.requireCanRead(campaign, colleague);
        campaign.complete(analyst);
        CampaignAccess.requireCanRead(campaign, colleague);
    }

    @Test
    void anyOrganizationManagerCanDeleteOnlyDrafts() {
        var campaign = campaign();
        var colleague = user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(1L));
        campaign.requireDeletableBy(colleague);
        campaign.start(analyst);
        assertThrows(ConflictException.class, () -> campaign.requireDeletableBy(colleague));
        campaign.pause(analyst);
        assertThrows(ConflictException.class, () -> campaign.requireDeletableBy(colleague));
        campaign.complete(analyst);
        assertThrows(ConflictException.class, () -> campaign.requireDeletableBy(colleague));
    }

    @Test
    void readAndDeleteRejectForeignManagersAndOtherRoles() {
        var campaign = campaign();
        var foreignManager = user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(2L));
        for (User actor : List.of(user(7L, UserRole.CYBERSECURITY_ANALYST, organization), foreignManager,
                user(4L, UserRole.EMPLOYEE, organization),
                user(5L, UserRole.CYBERSECURITY_ENGINEER, organization))) {
            assertThrows(PermissionDeniedException.class, () -> CampaignAccess.requireCanRead(campaign, actor));
            assertThrows(PermissionDeniedException.class, () -> campaign.requireDeletableBy(actor));
        }
        assertThrows(PermissionDeniedException.class, () -> CampaignAccess.requireCanRead(campaign, null));
        assertThrows(PermissionDeniedException.class, () -> campaign.requireDeletableBy(null));
    }

    private Campaign campaign() {
        var template = new PhishingTemplate(1L, "Template", null, null, null, null, null, null, null, manager);
        return new Campaign(1L, "Campaign", template, manager, analyst, List.of());
    }

    private static User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "email", "hash", null, null, role, organization);
    }
}
