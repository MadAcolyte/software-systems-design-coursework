package com.dev.backend.campaign;

/**
 * Where one participant is in a campaign; {@link CampaignStatus} describes the campaign as a whole.
 * Values are stored by name, so renaming one requires updating existing rows.
 */
public enum ParticipantState {
    PENDING,
    SENT,
    COMPLETED
}
