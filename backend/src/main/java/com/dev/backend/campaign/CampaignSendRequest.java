package com.dev.backend.campaign;

/** Sender must be the connected Gmail account or its verified alias. */
public record CampaignSendRequest(String sender) {}
