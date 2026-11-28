package com.dev.backend.persuasion;

import com.dev.backend.ai.GeminiProperties;
import com.dev.backend.organization.Organization;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and saves the AI settings of one organization. Every operation takes the organization
 * explicitly, so one organization's change can never reach another's settings. Organizations that
 * never saved settings get the server defaults from the environment.
 */
@Service
public class AiSettingsService {
    private final OrganizationAiSettingsRepo settings;
    private final GeminiProperties gemini;
    private final PersuasionProperties persuasion;

    public AiSettingsService(OrganizationAiSettingsRepo settings, GeminiProperties gemini,
                             PersuasionProperties persuasion) {
        this.settings = settings;
        this.gemini = gemini;
        this.persuasion = persuasion;
    }

    @Transactional(readOnly = true)
    public AiSettings settingsFor(long organizationId) {
        return settings.findById(organizationId)
                .map(OrganizationAiSettings::toSettings)
                .orElseGet(this::serverDefaults);
    }

    @Transactional
    public AiSettings update(Organization organization, AiSettings changed) {
        OrganizationAiSettings stored = settings.findById(organization.getId()).orElse(null);
        if (stored == null) {
            settings.save(new OrganizationAiSettings(organization, changed));
        } else {
            stored.change(changed);
        }
        return changed;
    }

    private AiSettings serverDefaults() {
        return new AiSettings(gemini.getModel(), persuasion.getMaxReplies(), persuasion.getMaxGenerationAttempts());
    }
}
