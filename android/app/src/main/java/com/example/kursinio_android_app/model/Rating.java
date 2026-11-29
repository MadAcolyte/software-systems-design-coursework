package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Darbuotojo mokymo įvertinimas (1-5) ir komentaras. */
@Getter
@Setter
@NoArgsConstructor
public class Rating {
    private long id;
    private long trainingId;
    private int score;
    private String comment;
    private LocalDateTime createdAt;

    @Override
    public String toString() {
        return score + "/5";
    }
}
