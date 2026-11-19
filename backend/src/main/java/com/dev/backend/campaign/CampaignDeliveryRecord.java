package com.dev.backend.campaign;

import java.time.Instant;

/** Sending progress for the analyst; SENT means Gmail accepted the message. */
public record CampaignDeliveryRecord(String recipient, DeliveryStatus status, Instant sentAt) {}
