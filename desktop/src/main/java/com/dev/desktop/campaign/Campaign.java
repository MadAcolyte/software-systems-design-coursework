package com.dev.desktop.campaign;

import java.time.Instant;
import java.util.List;

/**
 * A phishing campaign as the backend returns it. The lifecycle checks mirror the backend's Campaign rules,
 * so screens enable only the actions whose requests can succeed.
 */
public record Campaign(long id, String name, CampaignStatus status, TemplateOption template, Person analyst,
                       List<Person> targets, Instant createdAt, Instant completedAt) {
    public Campaign {
        targets = List.copyOf(targets);
    }

    public boolean editable() {
        return status == CampaignStatus.DRAFT;
    }

    public boolean deletable() {
        return status == CampaignStatus.DRAFT;
    }

    public boolean startable() {
        return status == CampaignStatus.DRAFT;
    }

    public boolean pausable() {
        return status == CampaignStatus.ACTIVE;
    }

    public boolean resumable() {
        return status == CampaignStatus.PAUSED;
    }

    public boolean completable() {
        return status == CampaignStatus.ACTIVE || status == CampaignStatus.PAUSED;
    }

    /** Emails can be queued only while the campaign is active. */
    public boolean acceptsEmails() {
        return status == CampaignStatus.ACTIVE;
    }
}
