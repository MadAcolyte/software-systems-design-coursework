package com.example.kursinio_android_app.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Trumpa vartotojo informacija, kurią serveris įdeda į kampaniją. */
@Getter
@Setter
@NoArgsConstructor
public class Person {
    private long id;
    private String name;
    private String surname;
    private String email;
    private String role;

    public String getFullName() {
        return name + " " + surname;
    }

    @Override
    public String toString() {
        return getFullName() + " (" + email + ")";
    }
}
