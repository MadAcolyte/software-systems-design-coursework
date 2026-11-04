package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.client.DesktopClient;
import java.util.List;
import phishing_simulation.com.phishing_simulation_system.desktop.client.ReadClient;
import java.util.concurrent.CompletionStage;

final class SimulationAssignmentsApi {
    private static final String CAMPAIGNS = "/api/campaigns";

    CompletionStage<CampaignDto[]> campaigns(ReadClient client) {
        return client.get(CAMPAIGNS, CampaignDto[].class);
    }

    CompletionStage<Choices> choices(ReadClient client) {
        var templates = client.get("/api/templates", Template[].class);
        var analysts = client.get("/api/users?role=CYBERSECURITY_ANALYST", User[].class);
        var employees = client.get("/api/users?role=EMPLOYEE", User[].class);
        return templates.thenCombine(analysts, TemplateAnalysts::new)
                .thenCombine(employees, (pair, users) ->
                        new Choices(List.of(pair.templates()), List.of(pair.analysts()), List.of(users)));
    }

    CompletionStage<CampaignDto> read(ReadClient client, long id) {
        return client.get(CAMPAIGNS + "/" + id, CampaignDto.class);
    }

    CompletionStage<CampaignDto> save(DesktopClient client, Long id, Input input) {
        return client.request(id == null ? "POST" : "PUT",
                id == null ? CAMPAIGNS : CAMPAIGNS + "/" + id, input, CampaignDto.class);
    }

    CompletionStage<Void> delete(DesktopClient client, long id) {
        return client.request("DELETE", CAMPAIGNS + "/" + id, null, Void.class);
    }

    record Choices(List<Template> templates, List<User> analysts, List<User> employees) {}
    private record TemplateAnalysts(Template[] templates, User[] analysts) {}
}
