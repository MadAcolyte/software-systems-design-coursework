package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Prisijungęs vartotojas (atsakymas iš /auth/me). Slaptažodžio serveris negrąžina. */
@Getter
@Setter
@NoArgsConstructor
public class User {
    public static final String ROLE_ANALYST = "CYBERSECURITY_ANALYST";
    public static final String ROLE_EMPLOYEE = "EMPLOYEE";

    private long id;
    private String name;
    private String surname;
    private String email;
    private String role;
    private LocalDateTime createdAt;
    private LocalDateTime lastLoginAt;
    // Serveris slaptažodžio negrąžina; laukas reikalingas, kad SessionManager galėtų jį išvalyti (setPassword(null)).
    private String password;

    public boolean isAnalyst() {
        return ROLE_ANALYST.equals(role);
    }

    public boolean isEmployee() {
        return ROLE_EMPLOYEE.equals(role);
    }

    public String getFullName() {
        return name + " " + surname;
    }

    @Override
    public String toString() {
        return getFullName() + " (" + email + ")";
    }
}
