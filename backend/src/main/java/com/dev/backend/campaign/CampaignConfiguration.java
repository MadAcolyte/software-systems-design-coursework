package com.dev.backend.campaign;

import java.util.List;

/** Only configuration is client-controlled; ownership and lifecycle come from the server. */
public record CampaignConfiguration(String name, Long templateId, Long analystId, List<Long> targetIds) {}
