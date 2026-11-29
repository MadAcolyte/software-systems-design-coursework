package com.example.kursinio_android_app.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Kampanijoje naudojamo phishing šablono pavadinimas ir sudėtingumas. */
@Getter
@Setter
@NoArgsConstructor
public class TemplateSummary {
    private long id;
    private String name;
    private String difficulty;

    @Override
    public String toString() {
        return name + " (" + difficulty + ")";
    }
}
