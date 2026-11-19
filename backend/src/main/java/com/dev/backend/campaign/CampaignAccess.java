package com.dev.backend.campaign;

import com.dev.backend.error.PermissionDeniedException;
import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;

/** Decides who may read, configure and operate a campaign; failed checks throw before state changes. */
public final class CampaignAccess {
    private CampaignAccess() {
    }

    /** Allows an organization manager or the campaign's assigned analyst to read campaign data. */
    public static void requireCanRead(Campaign campaign, User actor) {
        if (actor != null && actor.getRole() == UserRole.CYBERSECURITY_ANALYST) {
            requireAssignedAnalyst(campaign.getOrganization(), campaign.getAnalyst(), actor);
            return;
        }
        requireManager(campaign.getOrganization(), actor);
    }

    static void requireValidCreator(User manager) {
        requireRole(manager, UserRole.CYBERSECURITY_MANAGER);
        manager.requireOrganizationId();
    }

    static void requireManager(Organization organization, User actor) {
        requireRole(actor, UserRole.CYBERSECURITY_MANAGER);
        requireSameOrganization(organization, actor);
    }

    static void requireAssignedAnalyst(Organization organization, User analyst, User actor) {
        requireRole(actor, UserRole.CYBERSECURITY_ANALYST);
        requireSameOrganization(organization, actor);
        if (!analyst.getId().equals(actor.getId())) {
            throw new PermissionDeniedException("Only the assigned analyst can operate this campaign");
        }
    }

    /** Only an analyst from the campaign's own organization can be assigned to it. */
    static void requireAssignableAnalyst(Organization organization, User analyst) {
        requireRole(analyst, UserRole.CYBERSECURITY_ANALYST);
        requireSameOrganization(organization, analyst);
    }

    static void requireSameOrganization(Organization organization, User user) {
        if (!organization.equals(user.getOrganization())) {
            throw new PermissionDeniedException("User must belong to the campaign organization");
        }
    }

    private static void requireRole(User user, UserRole role) {
        if (user == null || user.getRole() != role) {
            throw new PermissionDeniedException("Required role: " + role);
        }
    }
}
