package com.dev.backend.campaign;

import com.dev.backend.template.TemplateSummary;
import com.dev.backend.user.UserSummary;

import java.time.Instant;
import java.util.List;

public record CampaignResponse(Long id, String name, CampaignStatus status, Instant createdAt, Instant completedAt,
                               TemplateSummary template, UserSummary createdBy, UserSummary analyst,
                               List<UserSummary> targets) {
    public static CampaignResponse from(Campaign campaign) {
        return new CampaignResponse(campaign.getId(), campaign.getName(), campaign.getStatus(),
                campaign.getCreatedAt(), campaign.getCompletedAt(),
                TemplateSummary.from(campaign.getTemplate()),
                UserSummary.from(campaign.getCreatedBy()), UserSummary.from(campaign.getAnalyst()),
                campaign.getTargets().stream().map(UserSummary::from).toList());
    }
}
