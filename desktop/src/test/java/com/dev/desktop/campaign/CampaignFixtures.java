package com.dev.desktop.campaign;

public final class CampaignFixtures {
    private CampaignFixtures() {}

    public static final String CAMPAIGN = """
            {"id":7,"name":"Awareness","status":"DRAFT",
             "template":{"id":2,"name":"Invoice"},
             "analyst":{"id":3,"name":"Anna","surname":"Nowak","email":"anna@example.com","role":"CYBERSECURITY_ANALYST"},
             "targets":[{"id":4,"name":"Jan","surname":"Test","email":"jan@example.com","role":"EMPLOYEE"}],
             "createdAt":"2026-11-18T09:00:00Z","completedAt":null}
            """;

    public static final String SUMMARY = """
            {"campaignId":7,"targeted":2,
             "outcomes":{"UNDETERMINED":1,"FAILED":1,"SUCCESSFUL_DETECTION":0},
             "deliveries":{"PENDING":0,"PROCESSING":0,"SENT":1,"FAILED":0,"UNKNOWN":0},
             "participants":[
               {"id":4,"name":"Jan","surname":"Test","email":"jan@example.com","state":"COMPLETED",
                "outcome":"FAILED","delivery":"SENT","sentAt":"2026-11-18T10:00:00Z"},
               {"id":5,"name":"Eva","surname":"Test","email":"eva@example.com","state":"PENDING",
                "outcome":"UNDETERMINED","delivery":null,"sentAt":null}]}
            """;
}
