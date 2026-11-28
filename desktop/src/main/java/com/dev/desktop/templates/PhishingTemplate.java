package com.dev.desktop.templates;

/** A phishing email template managed by the engineer. {@code bodyHtml} holds imported HTML. */
public record PhishingTemplate(long id, String name, String description, String subject,
                               String bodyHtml, String landingPageUrl, Difficulty difficulty) {
}
