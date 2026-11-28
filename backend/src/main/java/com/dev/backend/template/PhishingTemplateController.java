package com.dev.backend.template;

import com.dev.backend.user.User;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** HTTP mapping for template administration; the rules live in {@link TemplateService}. */
@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class PhishingTemplateController {
    private final TemplateService templateService;

    public PhishingTemplateController(TemplateService templateService) {
        this.templateService = templateService;
    }

    @GetMapping("/templates")
    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_ENGINEER','CYBERSECURITY_MANAGER')")
    public List<TemplateResponse> getAllTemplates(@AuthenticationPrincipal User actor) {
        return templateService.templatesOf(actor).stream().map(TemplateResponse::from).toList();
    }

    @GetMapping("/templates/{id}")
    @PreAuthorize("hasAnyAuthority('CYBERSECURITY_ENGINEER','CYBERSECURITY_MANAGER')")
    public TemplateResponse getTemplateById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return TemplateResponse.from(templateService.find(id, actor));
    }

    @PostMapping("/templates")
    public TemplateResponse createTemplate(@RequestBody TemplateRequest request, @AuthenticationPrincipal User actor) {
        return TemplateResponse.from(templateService.create(request, actor));
    }

    @PutMapping("/templates/{id}")
    public TemplateResponse updateTemplate(@PathVariable("id") Long id, @RequestBody TemplateRequest edit,
                                           @AuthenticationPrincipal User actor) {
        return TemplateResponse.from(templateService.update(id, edit, actor));
    }

    /** Kept as DELETE so existing clients work; the template is archived, not removed. */
    @DeleteMapping("/templates/{id}")
    public TemplateResponse archiveTemplate(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return TemplateResponse.from(templateService.archive(id, actor));
    }
}
