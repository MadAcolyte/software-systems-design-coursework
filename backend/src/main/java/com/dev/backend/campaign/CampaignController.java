package com.dev.backend.campaign;

import com.dev.backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class CampaignController {

    @Autowired
    private CampaignService campaignService;

    @Autowired
    private CampaignDeliveryService campaignDeliveryService;

    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_MANAGER', 'CYBERSECURITY_ANALYST')")
    @GetMapping(value = "/campaigns")
    public Iterable<Campaign> getAllCampaigns(@AuthenticationPrincipal User actor) {
        return campaignService.getAllCampaigns(actor);
    }

    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_MANAGER', 'CYBERSECURITY_ANALYST')")
    @GetMapping(value = "/campaigns/{id}")
    public Campaign getCampaignById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return campaignService.getCampaignById(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    @PostMapping(value = "/campaigns")
    public Campaign createCampaign(@RequestBody CampaignConfiguration request,
                                   @AuthenticationPrincipal User actor) {
        return campaignService.createCampaign(request, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    @PutMapping(value = "/campaigns/{id}")
    public Campaign updateCampaign(@PathVariable("id") Long id, @RequestBody CampaignConfiguration request,
                                   @AuthenticationPrincipal User actor) {
        return campaignService.updateCampaign(id, request, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    @DeleteMapping(value = "/campaigns/{id}")
    public Campaign deleteCampaign(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return campaignService.deleteCampaign(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @PostMapping(value = "/campaigns/{id}/start")
    public void startCampaign(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal User actor) {
        campaignService.startCampaign(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @GetMapping("/campaigns/{id}/deliveries")
    public List<CampaignDeliveryRecord> getDeliveries(@PathVariable("id") Long id,
                                                     @AuthenticationPrincipal User actor) {
        return campaignDeliveryService.getDeliveries(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @PostMapping("/campaigns/{id}/send")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void queueDeliveries(@PathVariable("id") Long id, @RequestBody CampaignSendRequest request,
                                @AuthenticationPrincipal User actor) {
        campaignDeliveryService.queueDeliveries(id, actor, request.sender());
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @PostMapping(value = "/campaigns/{id}/pause")
    public void pauseCampaign(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal User actor) {
        campaignService.pauseCampaign(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @PostMapping(value = "/campaigns/{id}/resume")
    public void resumeCampaign(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal User actor) {
        campaignService.startCampaign(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_ANALYST')")
    @PostMapping(value = "/campaigns/{id}/complete")
    public void completeCampaign(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal User actor) {
        campaignService.completeCampaign(id, actor);
    }

    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    @GetMapping(value = "/campaigns/{id}/summary")
    public Campaign getCampaignSummary(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return campaignService.getCampaignById(id, actor);
    }
}
