package com.dev.backend.campaign;

import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CampaignSummaryService {
    private final CampaignRepo campaigns;
    private final CampaignResultRepo results;

    public CampaignSummaryService(CampaignRepo campaigns, CampaignResultRepo results) {
        this.campaigns = campaigns;
        this.results = results;
    }

    /** Only a manager of the campaign's organization may read its results. */
    @Transactional(readOnly = true)
    public CampaignSummary getSummary(Long campaignId, User actor) {
        Campaign campaign = campaigns.findById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireManager(campaign.getOrganization(), actor);
        campaign.requireSingleOrganization();
        return CampaignSummary.of(campaign, results.findAllByCampaign_Id(campaignId));
    }
}
