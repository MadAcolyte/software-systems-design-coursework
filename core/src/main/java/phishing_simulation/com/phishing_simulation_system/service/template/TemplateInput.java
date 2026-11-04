package phishing_simulation.com.phishing_simulation_system.service.template;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;

import java.util.Objects;

/**
 * Values entered in the phishing-template editor before domain validation.
 */
public record TemplateInput(
        String title,
        String subjectLine,
        String bodyHtml,
        String landingPageUrl,
        int complexityLevel
) {
    public static TemplateInput blank() {
        return new TemplateInput("", "", "", "", 1);
    }

    public static TemplateInput from(PhishingTemplate template) {
        Objects.requireNonNull(template, "Template is required");
        return new TemplateInput(template.getTitle(), template.getSubjectLine(), template.getBodyHtml(),
                template.getFakeLandingPageUrl(), template.getComplexityLevel());
    }
}
