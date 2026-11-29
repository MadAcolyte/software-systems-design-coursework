package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class Training {
    private long id;
    private String title;
    private String description;
    private String learningContent;
    private String materialUrl;
    private LocalDateTime createdAt;
    // Lombok boolean laukui sugeneruoja isActive() ir setActive().
    private boolean active;

    @Override
    public String toString() {
        return title;
    }
}
