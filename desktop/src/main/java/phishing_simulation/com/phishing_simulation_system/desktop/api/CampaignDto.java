package phishing_simulation.com.phishing_simulation_system.desktop.api;

import java.util.List;

public record CampaignDto(long id, String name, String status, long templateId, long managerId,
                          long analystId, String startsAt, String endsAt, String createdAt,
                          List<Long> employeeIds, String completedAt, String completionReason) {
    public CampaignDto {
        name = WireValues.required(name, "name");
        status = WireValues.required(status, "status");
        startsAt = WireValues.requiredTimestamp(startsAt, "startsAt");
        endsAt = WireValues.requiredTimestamp(endsAt, "endsAt");
        createdAt = WireValues.timestamp(createdAt);
        completedAt = WireValues.timestamp(completedAt);
        employeeIds = WireValues.items(employeeIds);
    }
    public record Input(String name, Long templateId, Long analystId, String startsAt,
                        String endsAt, List<Long> employeeIds) {
        public Input {
            employeeIds = WireValues.items(employeeIds);
        }
    }

    public record User(long id, String fullName, String email, String role) {
        public User {
            fullName = WireValues.required(fullName, "fullName");
            email = WireValues.required(email, "email");
            role = WireValues.required(role, "role");
        }
        @Override
        public String toString() {
            return fullName + " (" + email + ")";
        }
    }

    public record Template(long id, String title, String subjectLine, int complexityLevel, String scenario,
                           String persona) {
        public Template { title = WireValues.required(title, "title"); }
        @Override
        public String toString() {
            return title;
        }
    }
}
