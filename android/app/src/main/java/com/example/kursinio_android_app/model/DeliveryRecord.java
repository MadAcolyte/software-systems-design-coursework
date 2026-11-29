package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Vieno laiško siuntimo būsena. SENT reiškia, kad Gmail laišką priėmė. */
@Getter
@Setter
@NoArgsConstructor
public class DeliveryRecord {
    private String recipient;
    private String status;
    private LocalDateTime sentAt;

    @Override
    public String toString() {
        return recipient + " (" + status + ")";
    }
}
