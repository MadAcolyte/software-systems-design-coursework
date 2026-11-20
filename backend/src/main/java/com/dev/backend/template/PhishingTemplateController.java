package com.dev.backend.template;

import com.dev.backend.error.ConflictException;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.TemplateRepo;
import com.dev.backend.user.User;
import jakarta.persistence.EntityManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class PhishingTemplateController {
    private final TemplateRepo templates;
    private final EntityManager entities;

    public PhishingTemplateController(TemplateRepo templates, EntityManager entities) {
        this.templates = templates;
        this.entities = entities;
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_ENGINEER','CYBERSECURITY_MANAGER')")
    public List<TemplateResponse> getAllTemplates(@AuthenticationPrincipal User actor) {
        return templates.findAllByCreatedBy_Organization_Id(actor.requireOrganizationId()).stream()
                .map(TemplateResponse::from).toList();
    }

    @GetMapping("/templates/{id}")
    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_ENGINEER','CYBERSECURITY_MANAGER')")
    public TemplateResponse getTemplateById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return TemplateResponse.from(findTemplate(id, actor));
    }

    private PhishingTemplate findTemplate(Long id, User actor) {
        return templates.findByIdAndCreatedBy_Organization_Id(id, actor.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("Template not found"));
    }

    public record TemplateRequest(Long id, String name, String description, String subject, String bodyHtml,
                                  String landingPageUrl, TemplateDifficulty difficulty) {}

    @PostMapping("/templates")
    @Transactional
    public TemplateResponse createTemplate(@RequestBody TemplateRequest request, @AuthenticationPrincipal User actor) {
        actor.requireOrganizationId();
        if (request.id() == null) {
            throw new InvalidInputException("Template ID is required");
        }
        if (templates.existsById(request.id())) {
            throw new ConflictException("Template ID unavailable");
        }
        Instant now = Instant.now();
        PhishingTemplate template = new PhishingTemplate(request.id(), request.name(), request.description(),
                request.subject(), request.bodyHtml(), request.landingPageUrl(), request.difficulty(), now, now, actor);
        entities.persist(template);
        return TemplateResponse.from(template);
    }

    @PutMapping("/templates/{id}")
    @Transactional
    public TemplateResponse updateTemplate(@PathVariable("id") Long id, @RequestBody TemplateRequest edit,
                                           @AuthenticationPrincipal User actor) {
        PhishingTemplate template = findTemplate(id, actor);
        template.setName(edit.name());
        template.setDescription(edit.description());
        template.setSubject(edit.subject());
        template.setBodyHtml(edit.bodyHtml());
        template.setLandingPageUrl(edit.landingPageUrl());
        template.setDifficulty(edit.difficulty());
        template.setUpdatedAt(Instant.now());
        return TemplateResponse.from(template);
    }

    @DeleteMapping("/templates/{id}")
    @Transactional
    public TemplateResponse deleteTemplate(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        PhishingTemplate template = findTemplate(id, actor);
        templates.delete(template);
        return TemplateResponse.from(template);
    }
}
