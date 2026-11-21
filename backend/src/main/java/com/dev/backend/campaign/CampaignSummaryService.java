package com.dev.backend.campaign;

import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CampaignSummaryService {
    private final CampaignRepo campaigns;
    private final CampaignResultRepo results;

    public CampaignSummaryService(CampaignRepo campaigns, CampaignResultRepo results) {
        this.campaigns = campaigns;
        this.results = results;
    }

    /** A manager of the campaign's organization or the campaign's assigned analyst may read its results. */
    @Transactional(readOnly = true)
    public CampaignSummary getSummary(Long campaignId, User actor) {
        Campaign campaign = findCampaignReadableBy(actor, campaignId);
        List<CampaignResult> campaignResults = results.findAllByCampaign_Id(campaignId);

        return CampaignSummary.of(campaign, campaignResults);
    }

    private Campaign findCampaignReadableBy(User actor, Long campaignId) {
        Campaign campaign = campaigns.findById(campaignId)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
        CampaignAccess.requireCanRead(campaign, actor);
        // Legacy campaigns may target several organizations; their results cannot be summarized safely.
        campaign.requireSingleOrganization();
        return campaign;
    }
}
