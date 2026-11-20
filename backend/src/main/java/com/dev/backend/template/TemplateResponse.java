package com.dev.backend.template;

import java.time.Instant;

public record TemplateResponse(Long id, String name, String description, String subject, String bodyHtml,
                               String landingPageUrl, TemplateDifficulty difficulty,
                               Instant createdAt, Instant updatedAt, Long createdById) {
    public static TemplateResponse from(PhishingTemplate template) {
        return new TemplateResponse(template.getId(), template.getName(), template.getDescription(),
                template.getSubject(), template.getBodyHtml(), template.getLandingPageUrl(),
                template.getDifficulty(), template.getCreatedAt(), template.getUpdatedAt(),
                template.getCreatedBy() == null ? null : template.getCreatedBy().getId());
    }
}
