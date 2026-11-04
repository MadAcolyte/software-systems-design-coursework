package phishing_simulation.com.phishing_simulation_system.service.template;

/**
 * Data extracted from a template file and offered to the user for review.
 */
public record ImportedTemplate(String suggestedTitle, String bodyHtml) {
    public TemplateInput toEditorInput() {
        return new TemplateInput(suggestedTitle, suggestedTitle, bodyHtml, "", 1);
    }
}
