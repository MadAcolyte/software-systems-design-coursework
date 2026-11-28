package com.dev.backend.template;

/** The editable content of a phishing template. The ID and owner are assigned by the server. */
public record TemplateRequest(String name, String description, String subject, String bodyHtml,
                              String landingPageUrl, TemplateDifficulty difficulty) {
}
