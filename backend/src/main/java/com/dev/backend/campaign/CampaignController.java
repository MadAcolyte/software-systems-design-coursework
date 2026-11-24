package com.dev.backend.campaign;

import com.dev.backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Managers configure draft campaigns; the assigned analyst runs them, sends their emails and reads their results. */
@RestController
@RequestMapping("/campaigns")
public class CampaignController {
    private static final String MANAGER = "hasAuthority('CYBERSECURITY_MANAGER')";
    private static final String ANALYST = "hasAuthority('CYBERSECURITY_ANALYST')";
    private static final String MANAGER_OR_ANALYST = "hasAnyAuthority('CYBERSECURITY_MANAGER', 'CYBERSECURITY_ANALYST')";

    private final CampaignService campaignService;
    private final CampaignDeliveryService campaignDeliveryService;
    private final CampaignSummaryService campaignSummaryService;

    public CampaignController(CampaignService campaignService, CampaignDeliveryService campaignDeliveryService,
                              CampaignSummaryService campaignSummaryService) {
        this.campaignService = campaignService;
        this.campaignDeliveryService = campaignDeliveryService;
        this.campaignSummaryService = campaignSummaryService;
    }

    @PreAuthorize(MANAGER_OR_ANALYST)
    @GetMapping
    public List<CampaignResponse> getAllCampaigns(@AuthenticationPrincipal User actor) {
        return campaignService.getAllCampaigns(actor).stream().map(CampaignResponse::from).toList();
    }

    @PreAuthorize(MANAGER_OR_ANALYST)
    @GetMapping("/{id}")
    public CampaignResponse getCampaignById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return CampaignResponse.from(campaignService.getCampaignById(id, actor));
    }

    @PreAuthorize(MANAGER_OR_ANALYST)
    @GetMapping("/{id}/summary")
    public CampaignSummary getCampaignSummary(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return campaignSummaryService.getSummary(id, actor);
    }

    @PreAuthorize(MANAGER)
    @PostMapping
    public CampaignResponse createCampaign(@RequestBody CampaignConfiguration request,
                                           @AuthenticationPrincipal User actor) {
        return CampaignResponse.from(campaignService.createCampaign(request, actor));
    }

    @PreAuthorize(MANAGER)
    @PutMapping("/{id}")
    public CampaignResponse updateCampaign(@PathVariable("id") Long id, @RequestBody CampaignConfiguration request,
                                           @AuthenticationPrincipal User actor) {
        return CampaignResponse.from(campaignService.updateCampaign(id, request, actor));
    }

    @PreAuthorize(MANAGER)
    @DeleteMapping("/{id}")
    public CampaignResponse deleteCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return CampaignResponse.from(campaignService.deleteCampaign(id, actor));
    }

    @PreAuthorize(ANALYST)
    @PostMapping("/{id}/start")
    public void startCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        campaignService.startCampaign(id, actor);
    }

    @PreAuthorize(ANALYST)
    @PostMapping("/{id}/pause")
    public void pauseCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        campaignService.pauseCampaign(id, actor);
    }

    @PreAuthorize(ANALYST)
    @PostMapping("/{id}/resume")
    public void resumeCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        campaignService.startCampaign(id, actor);
    }

    @PreAuthorize(ANALYST)
    @PostMapping("/{id}/complete")
    public void completeCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        campaignService.completeCampaign(id, actor);
    }

    @PreAuthorize(ANALYST)
    @PostMapping("/{id}/send")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void queueDeliveries(@PathVariable("id") Long id, @RequestBody CampaignSendRequest request,
                                @AuthenticationPrincipal User actor) {
        campaignDeliveryService.queueDeliveries(id, actor, request.sender());
    }

    @PreAuthorize(ANALYST)
    @GetMapping("/{id}/deliveries")
    public List<CampaignDeliveryRecord> getDeliveries(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return campaignDeliveryService.getDeliveries(id, actor);
    }
}
