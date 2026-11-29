package com.example.kursinio_android_app.model;

import java.util.List;
import java.util.Map;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Kampanijos rezultatai: kiek darbuotojų kokiu rezultatu baigė ir kiek laiškų išsiųsta. */
@Getter
@Setter
@NoArgsConstructor
public class CampaignSummary {
    private long campaignId;
    private int targeted;
    private Map<String, Integer> outcomes;
    private Map<String, Integer> deliveries;
    private List<Participant> participants;

    @Override
    public String toString() {
        return "CampaignSummary[campaignId=" + campaignId + ", targeted=" + targeted + "]";
    }
}
