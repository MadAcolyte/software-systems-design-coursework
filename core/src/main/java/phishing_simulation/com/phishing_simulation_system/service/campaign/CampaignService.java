package phishing_simulation.com.phishing_simulation_system.service.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.*;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.CampaignRepository;
import phishing_simulation.com.phishing_simulation_system.domain.training.TrainingAssignment;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public class CampaignService {
    private final CampaignRepository repository;
    private final Clock clock;

    public CampaignService(CampaignRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "Campaign repository is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    static void startCampaignAt(Campaign campaign, Instant now) {
        Objects.requireNonNull(campaign, "Campaign is required");
        Objects.requireNonNull(now, "Time is required");
        if (!campaign.getSchedule().contains(now)) {
            throw new IllegalStateException("Campaign can start only during its scheduled dates");
        }
        campaign.start();
    }

    static void completeCampaignAt(Campaign campaign, Instant now) {
        Objects.requireNonNull(campaign, "Campaign is required");
        Objects.requireNonNull(now, "Time is required");
        if (campaign.getStatus() != CampaignStatus.ACTIVE && campaign.getStatus() != CampaignStatus.PAUSED) {
            throw new IllegalStateException("Only active or paused campaigns can complete");
        }

        if (now.isBefore(campaign.getCreatedAt())) {
            throw new IllegalArgumentException("Completion precedes campaign creation");
        }
        // Validate all results first, so an invalid timestamp cannot close only some of them.
        for (CampaignResult result : campaign.getTargets()) {
            if (result.getLastObservedAt() != null && now.isBefore(result.getLastObservedAt())) {
                throw new IllegalArgumentException("Completion precedes a recorded result action");
            }
        }
        for (CampaignResult result : campaign.getTargets()) {
            result.close(now);
        }
        campaign.recordCompletion(now);
    }

    public Campaign create(String name, PhishingTemplate template, User manager, User analyst, Instant startsAt, Instant endsAt) {
        CampaignSchedule schedule = new CampaignSchedule(startsAt, endsAt);
        Campaign campaign = new Campaign(name, template, manager, analyst, schedule, clock.instant());
        repository.save(campaign);
        return campaign;
    }

    public List<Campaign> findAll() {
        return repository.findAll();
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public CampaignResult addTarget(Campaign campaign, User employee, Instant scheduledFor) {
        return addTarget(campaign, employee, scheduledFor, null);
    }

    public CampaignResult addTarget(Campaign campaign, User employee, Instant scheduledFor, TrainingAssignment assignment) {
        CampaignResult result = Objects.requireNonNull(campaign, "Campaign is required").addTarget(employee, scheduledFor, assignment);
        repository.save(campaign);
        return result;
    }

    public void start(Campaign campaign) {
        startAt(campaign, clock.instant());
    }

    void startAt(Campaign campaign, Instant now) {
        startCampaignAt(campaign, now);
        repository.save(campaign);
    }

    public void pause(Campaign campaign) {
        Objects.requireNonNull(campaign, "Campaign is required").pause();
        repository.save(campaign);
    }

    public void complete(Campaign campaign) {
        completeAt(campaign, clock.instant());
    }

    void expireDraftAt(Campaign campaign, Instant now) {
        if (campaign.getStatus() != CampaignStatus.DRAFT || now.isBefore(campaign.getSchedule().getEndsAt())) return;
        campaign.getTargets().forEach(result -> result.expire(now));
        repository.save(campaign);
    }

    void completeAt(Campaign campaign, Instant now) {
        completeCampaignAt(campaign, now);
        repository.save(campaign);
    }
}
