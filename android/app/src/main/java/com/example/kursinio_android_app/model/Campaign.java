package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;
import java.util.List;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class Campaign {
    public static final String DRAFT = "DRAFT";
    public static final String ACTIVE = "ACTIVE";
    public static final String PAUSED = "PAUSED";
    public static final String COMPLETED = "COMPLETED";

    private long id;
    private String name;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime completedAt;
    private TemplateSummary template;
    private Person createdBy;
    private Person analyst;
    private List<Person> targets;

    @Override
    public String toString() {
        return name + " (" + status + ")";
    }
}
