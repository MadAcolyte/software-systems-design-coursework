package com.dev.backend.template;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.Setter;

import com.dev.backend.user.User;

import java.time.Instant;

@Entity
@Table(name = "phishing_templates")
@Getter
public class PhishingTemplate {
    @Id
    private Long id;
    @Setter
    private String name;
    @Setter
    private String description;
    @Setter
    private String subject;
    @Setter
    @Lob
    private String bodyHtml;
    @Setter
    private String landingPageUrl;
    @Setter
    @Enumerated(EnumType.STRING)
    private TemplateDifficulty difficulty;
    private Instant createdAt;
    @Setter
    private Instant updatedAt;
    @ManyToOne
    @JoinColumn(name = "created_by_id")
    private User createdBy;

    protected PhishingTemplate() {
    }

    public PhishingTemplate(Long id, String name, String description, String subject,
                            String bodyHtml, String landingPageUrl, TemplateDifficulty difficulty,
                            Instant createdAt, Instant updatedAt, User createdBy) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.subject = subject;
        this.bodyHtml = bodyHtml;
        this.landingPageUrl = landingPageUrl;
        this.difficulty = difficulty;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.createdBy = createdBy;
    }
}
