package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Darbuotojui priskirtas mokymas. */
@Getter
@Setter
@NoArgsConstructor
public class TrainingAssignment {
    public static final String PENDING = "PENDING";
    public static final String COMPLETED = "COMPLETED";

    private long id;
    private String status;
    private LocalDateTime assignedAt;
    private LocalDateTime materialAcknowledgedAt;
    private LocalDateTime completedAt;
    private Training training;

    public boolean isCompleted() {
        return COMPLETED.equals(status);
    }

    @Override
    public String toString() {
        String title = training == null ? "-" : training.getTitle();
        return title + " (" + status + ")";
    }
}
