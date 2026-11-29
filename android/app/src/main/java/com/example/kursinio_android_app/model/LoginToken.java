package com.example.kursinio_android_app.model;

import java.time.LocalDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Atsakymas iš /auth/login. Žetonas galioja 1 valandą. */
@Getter
@Setter
@NoArgsConstructor
public class LoginToken {
    private String accessToken;
    private String tokenType;
    private LocalDateTime expiresAt;

    // Žetono nespausdiname, kad jis nepatektų į žurnalus.
    @Override
    public String toString() {
        return "LoginToken[expiresAt=" + expiresAt + "]";
    }
}
