package com.dev.desktop.manager;

final class ManagerFixtures {
    private ManagerFixtures() {}

    static final String CAMPAIGN = """
            {"id":7,"name":"Awareness","status":"DRAFT",
             "template":{"id":2,"name":"Invoice"},
             "analyst":{"id":3,"name":"Anna","surname":"Nowak","email":"anna@example.com","role":"CYBERSECURITY_ANALYST"},
             "targets":[{"id":4,"name":"Jan","surname":"Test","email":"jan@example.com","role":"EMPLOYEE"}],
             "createdAt":"2026-11-18T09:00:00Z","completedAt":null}
            """;
}
