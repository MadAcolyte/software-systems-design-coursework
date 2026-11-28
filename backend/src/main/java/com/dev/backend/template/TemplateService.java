package com.dev.backend.template;

import com.dev.backend.error.NotFoundException;
import com.dev.backend.user.User;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Phishing template administration inside the actor's organization. A template belongs to the
 * organization of the user who created it; templates of another organization are reported as not found.
 * Templates are archived, never deleted, because campaigns refer to them.
 */
@Service
public class TemplateService {
    private final TemplateRepo templates;
    private final Clock clock;

    @Autowired
    public TemplateService(TemplateRepo templates) {
        this(templates, Clock.systemUTC());
    }

    TemplateService(TemplateRepo templates, Clock clock) {
        this.templates = templates;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<PhishingTemplate> templatesOf(User actor) {
        return templates.findAllByCreatedBy_Organization_IdAndArchivedAtIsNull(actor.requireOrganizationId());
    }

    /** Archived templates are treated as gone: they are not found and cannot be edited. */
    @Transactional(readOnly = true)
    public PhishingTemplate find(Long id, User actor) {
        return templates.findByIdAndCreatedBy_Organization_IdAndArchivedAtIsNull(id, actor.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("Template not found"));
    }

    /** Creates the template owned by the actor; the database sequence assigns the ID. */
    @Transactional
    public PhishingTemplate create(TemplateRequest request, User actor) {
        actor.requireOrganizationId();
        Instant now = clock.instant();
        PhishingTemplate template = new PhishingTemplate(null, request.name(), request.description(),
                request.subject(), request.bodyHtml(), request.landingPageUrl(), request.difficulty(),
                now, now, actor);
        return templates.save(template);
    }

    @Transactional
    public PhishingTemplate update(Long id, TemplateRequest edit, User actor) {
        PhishingTemplate template = find(id, actor);
        template.setName(edit.name());
        template.setDescription(edit.description());
        template.setSubject(edit.subject());
        template.setBodyHtml(edit.bodyHtml());
        template.setLandingPageUrl(edit.landingPageUrl());
        template.setDifficulty(edit.difficulty());
        template.setUpdatedAt(clock.instant());
        return template;
    }

    /**
     * Withdraws the template instead of deleting the row: campaigns refer to it, and a deleted row
     * would either be refused by the database or erase that history.
     */
    @Transactional
    public PhishingTemplate archive(Long id, User actor) {
        PhishingTemplate template = find(id, actor);
        template.archive(clock.instant());
        return template;
    }
}
