package phishing_simulation.com.phishing_simulation_system.desktop.simulationassignments;

import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto;
import phishing_simulation.com.phishing_simulation_system.desktop.api.CampaignDto.*;
import phishing_simulation.com.phishing_simulation_system.desktop.common.CampaignTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class AssignmentPresentation {
    static final String ALL_STATUSES = "All statuses";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private AssignmentPresentation() {}

    static String template(CampaignDto campaign, Map<Long, Template> templates) {
        Template template = templates.get(campaign.templateId());
        return template == null ? "Template #" + campaign.templateId() : template.title();
    }

    static String analyst(CampaignDto campaign, Map<Long, User> analysts) {
        User analyst = analysts.get(campaign.analystId());
        return analyst == null ? "Analyst #" + campaign.analystId() : analyst.fullName();
    }

    static String schedule(CampaignDto campaign) {
        return TIME.format(CampaignTime.display(campaign.startsAt())) + " - "
                + TIME.format(CampaignTime.display(campaign.endsAt()));
    }

    static List<CampaignDto> filter(List<CampaignDto> campaigns, String search, String status,
                                    Map<Long, Template> templates, Map<Long, User> analysts) {
        String query = search.strip().toLowerCase(Locale.ROOT);
        return campaigns.stream().filter(c -> ALL_STATUSES.equals(status) || c.status().equals(status))
                .filter(c -> (c.name() + " " + template(c, templates) + " " + analyst(c, analysts))
                        .toLowerCase(Locale.ROOT).contains(query)).toList();
    }

    static Input input(String name, Template template, User analyst, LocalDate start, String startTime,
                       LocalDate end, String endTime, Collection<Long> employees) {
        return new Input(name, template == null ? null : template.id(), analyst == null ? null : analyst.id(),
                CampaignTime.read(start, startTime).toString(), CampaignTime.read(end, endTime).toString(),
                List.copyOf(employees));
    }
}
