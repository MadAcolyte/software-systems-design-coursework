package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Vienos phishing simuliacijos rezultatas darbuotojui. */
@Getter
@Setter
@NoArgsConstructor
public class EmployeeResult {
    private long campaignId;
    private String campaignName;
    private LocalDateTime sentAt;
    private String outcome;
    private LocalDateTime decidedAt;

    @Override
    public String toString() {
        return campaignName + " (" + outcome + ")";
    }
}
