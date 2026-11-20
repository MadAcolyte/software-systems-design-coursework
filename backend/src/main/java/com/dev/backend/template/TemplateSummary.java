package com.dev.backend.template;

/** The part of a template a campaign needs to show; the email body stays out of campaign responses. */
public record TemplateSummary(Long id, String name, TemplateDifficulty difficulty) {
    public static TemplateSummary from(PhishingTemplate template) {
        return new TemplateSummary(template.getId(), template.getName(), template.getDifficulty());
    }
}
