package com.example.kursinio_android_app.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Darbuotojas, kuriam analitikas gali priskirti mokymą. */
@Getter
@Setter
@NoArgsConstructor
public class Employee {
    private long id;
    private String name;
    private String surname;
    private String email;

    // Paprastas ArrayAdapter rodo būtent šį tekstą.
    @Override
    public String toString() {
        return name + " " + surname + " (" + email + ")";
    }
}
