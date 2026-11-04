package phishing_simulation.com.phishing_simulation_system.service.template;

import phishing_simulation.com.phishing_simulation_system.domain.campaign.PhishingTemplate;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.PhishingTemplateRepository;

import java.util.List;
import java.util.Objects;

public class TemplateService {
    private final PhishingTemplateRepository repository;

    public TemplateService(PhishingTemplateRepository repository) {
        this.repository = Objects.requireNonNull(repository, "Template repository is required");
    }

    public PhishingTemplate create(String title, String subjectLine, String bodyHtml,
                                   String landingPageUrl, int complexityLevel, User manager) {
        PhishingTemplate template = new PhishingTemplate(title, subjectLine, bodyHtml,
                landingPageUrl, complexityLevel, manager);
        repository.save(template);
        return template;
    }

    public PhishingTemplate create(TemplateInput input, User manager) {
        Objects.requireNonNull(input, "Template input is required");
        return create(input.title(), input.subjectLine(), input.bodyHtml(),
                input.landingPageUrl(), input.complexityLevel(), manager);
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void updateDetails(PhishingTemplate template, String title, String subjectLine,
                              String bodyHtml, String landingPageUrl) {
        PhishingTemplate stored = requireStored(template);
        stored.updateDetails(title, subjectLine, bodyHtml, landingPageUrl);
        repository.save(stored);
    }

    public PhishingTemplate update(PhishingTemplate template, TemplateInput input) {
        PhishingTemplate stored = requireStored(template);
        Objects.requireNonNull(input, "Template input is required");
        stored.updateDetails(input.title(), input.subjectLine(), input.bodyHtml(),
                input.landingPageUrl(), input.complexityLevel());
        repository.save(stored);
        return stored;
    }

    public boolean delete(PhishingTemplate template) {
        return repository.delete(requireStored(template));
    }

    public List<PhishingTemplate> findAll() {
        return repository.findAll();
    }

    private PhishingTemplate requireStored(PhishingTemplate template) {
        Objects.requireNonNull(template, "Template is required");
        Long id = template.getId();
        if (id == null) {
            throw new IllegalArgumentException("Template no longer exists");
        }
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Template no longer exists"));
    }
}
