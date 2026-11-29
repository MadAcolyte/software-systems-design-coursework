package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Vieno darbuotojo eiga kampanijoje. delivery == null, kai laiškas dar neįtrauktas į siuntimą. */
@Getter
@Setter
@NoArgsConstructor
public class Participant {
    private long id;
    private String name;
    private String surname;
    private String email;
    private String state;
    private String outcome;
    private String delivery;
    private LocalDateTime sentAt;

    public String getFullName() {
        return name + " " + surname;
    }

    @Override
    public String toString() {
        return getFullName() + " (" + outcome + ")";
    }
}
