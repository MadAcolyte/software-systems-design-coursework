package com.dev.backend.campaign;

import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.error.PermissionDeniedException;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.template.TemplateRepo;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import com.dev.backend.user.UserRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Loads and persists campaigns for application operations.
 * Campaign owns lifecycle transitions and their rules; callers supply the authenticated actor.
 */
@Service
public class CampaignService {
    private final CampaignRepo campaignRepo;
    private final TemplateRepo templateRepo;
    private final UserRepo userRepo;

    public CampaignService(CampaignRepo campaignRepo, TemplateRepo templateRepo, UserRepo userRepo) {
        this.campaignRepo = campaignRepo;
        this.templateRepo = templateRepo;
        this.userRepo = userRepo;
    }

    /** Managers see their organization's campaigns; analysts see only their assigned campaigns. */
    @Transactional(readOnly = true)
    public List<Campaign> getAllCampaigns(User actor) {
        List<Campaign> campaigns;
        if (actor != null && actor.getRole() == UserRole.CYBERSECURITY_ANALYST) {
            if (actor.getId() == null) {
                throw new PermissionDeniedException("An organization analyst is required");
            }
            campaigns = campaignRepo.findAllByOrganization_IdAndAnalyst_Id(actor.requireOrganizationId(), actor.getId());
        } else {
            CampaignAccess.requireValidCreator(actor);
            campaigns = campaignRepo.findAllByOrganization_Id(actor.requireOrganizationId());
        }
        campaigns.forEach(Campaign::requireSingleOrganization);
        return campaigns;
    }

    /** Analysts may read details only for campaigns assigned to them in their organization. */
    @Transactional(readOnly = true)
    public Campaign getCampaignById(Long id, User actor) {
        Campaign campaign = findCampaign(id);
        CampaignAccess.requireCanRead(campaign, actor);
        campaign.requireSingleOrganization();
        return campaign;
    }

    public Campaign createCampaign(CampaignConfiguration request, User actor) {
        CampaignAccess.requireValidCreator(actor);
        Campaign campaign = new Campaign(request.name(), findTemplate(request.templateId(), actor), actor,
                findUser(request.analystId()), findTargets(request.targetIds()));
        return campaignRepo.save(campaign);
    }

    @Transactional
    public Campaign updateCampaign(Long id, CampaignConfiguration request, User actor) {
        Campaign campaign = lockCampaign(id);
        // Check before the lookups below, so a foreign manager gets 403 rather than "Template not found".
        CampaignAccess.requireManager(campaign.getOrganization(), actor);
        campaign.update(actor, request.name(), findTemplate(request.templateId(), actor),
                findUser(request.analystId()), findTargets(request.targetIds()));
        return campaignRepo.save(campaign);
    }

    @Transactional
    public Campaign deleteCampaign(Long id, User actor) {
        Campaign campaign = lockCampaign(id);
        campaign.requireDeletableBy(actor);
        campaign.requireSingleOrganization();
        campaignRepo.delete(campaign);
        return campaign;
    }

    @Transactional
    public void startCampaign(Long id, User actor) {
        Campaign campaign = lockCampaign(id);
        campaign.start(actor);
        campaignRepo.save(campaign);
    }

    @Transactional
    public void pauseCampaign(Long id, User actor) {
        Campaign campaign = lockCampaign(id);
        campaign.pause(actor);
        campaignRepo.save(campaign);
    }

    @Transactional
    public void completeCampaign(Long id, User actor) {
        Campaign campaign = lockCampaign(id);
        campaign.complete(actor);
        campaignRepo.save(campaign);
    }

    private Campaign lockCampaign(Long id) {
        return campaignRepo.findLockedById(id)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private Campaign findCampaign(Long id) {
        return campaignRepo.findById(id)
                .orElseThrow(() -> new NotFoundException("Campaign not found"));
    }

    private PhishingTemplate findTemplate(Long id, User actor) {
        if (id == null) {
            throw new InvalidInputException("Template ID is required");
        }
        return templateRepo.findByIdAndCreatedBy_Organization_IdAndArchivedAtIsNull(id, actor.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("Template not found"));
    }

    private User findUser(Long id) {
        if (id == null) {
            throw new InvalidInputException("User ID is required");
        }
        User user = userRepo.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));
        if (!user.isActive()) {
            throw new InvalidInputException("User " + id + " is deactivated and cannot take part in a campaign");
        }
        return user;
    }

    private List<User> findTargets(List<Long> ids) {
        if (ids == null) {
            throw new InvalidInputException("Target IDs are required");
        }
        List<User> targets = new ArrayList<>();
        for (Long id : ids) {
            targets.add(findUser(id));
        }
        return targets;
    }
}
