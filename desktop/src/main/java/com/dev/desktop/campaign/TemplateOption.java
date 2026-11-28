package com.dev.desktop.campaign;

/** The phishing template a campaign uses, reduced to what campaign screens show. */
public record TemplateOption(long id, String name) {
    @Override
    public String toString() {
        return name;
    }
}
