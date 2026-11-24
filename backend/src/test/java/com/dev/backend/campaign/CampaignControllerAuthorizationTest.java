package com.dev.backend.campaign;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.BearerAuthFilter;
import com.dev.backend.auth.SecurityConfig;
import com.dev.backend.error.ApiExceptionHandler;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.CampaignRepo;
import com.dev.backend.repository.CampaignResultRepo;
import com.dev.backend.repository.GmailConnectionRepo;
import com.dev.backend.gmail.GmailConnection;
import com.dev.backend.gmail.GmailConnectionPurpose;
import com.dev.backend.repository.TemplateRepo;
import com.dev.backend.tracking.TrackingLinks;
import com.dev.backend.repository.UserRepo;
import com.dev.backend.template.PhishingTemplate;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class CampaignControllerAuthorizationTest {
    private AnnotationConfigWebApplicationContext context;
    private CampaignRepo repository;
    private AuthService auth;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        repository = context.getBean(CampaignRepo.class);
        auth = context.getBean(AuthService.class);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(FilterChainProxy.class)).build();
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, CampaignService.class, CampaignDeliveryService.class,
            CampaignSummaryService.class, ApiExceptionHandler.class, TrackingLinks.class})
    static class TestConfig {
        @Bean
        CampaignRepo repository() {
            return mock(CampaignRepo.class);
        }

        @Bean
        CampaignResultRepo results() { return mock(CampaignResultRepo.class); }

        @Bean
        GmailConnectionRepo connections() { return mock(GmailConnectionRepo.class); }

        @Bean
        TemplateRepo templates() {
            return mock(TemplateRepo.class);
        }

        @Bean
        UserRepo users() {
            return mock(UserRepo.class);
        }

        @Bean
        AuthService auth() {
            return mock(AuthService.class);
        }

        @Bean
        BearerAuthFilter filter(AuthService auth) {
            return new BearerAuthFilter(auth);
        }

        @Bean
        CampaignController controller(CampaignService campaigns, CampaignDeliveryService deliveries,
                                      CampaignSummaryService summaries) {
            return new CampaignController(campaigns, deliveries, summaries);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"start", "pause", "resume", "complete"})
    void enforcesAuthenticatedActorForEveryLifecycleOperation(String operation) throws Exception {
        Organization organization = new Organization(1L);
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
        Campaign campaign = new Campaign("Training", mock(PhishingTemplate.class),
                manager, analyst, List.of());
        if (!operation.equals("start")) {
            campaign.start(analyst);
        }
        if (operation.equals("resume")) {
            campaign.pause(analyst);
        }
        CampaignStatus initialStatus = campaign.getStatus();
        when(repository.findById(1L)).thenReturn(Optional.of(campaign));
        when(repository.findLockedById(1L)).thenReturn(Optional.of(campaign));
        String url = "/campaigns/1/" + operation;

        mvc.perform(post(url)).andExpect(status().isUnauthorized());
        when(auth.authenticate("invalid"))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        mvc.perform(post(url).header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);

        for (User forbidden : List.of(manager,
                user(3L, UserRole.EMPLOYEE, organization),
                user(4L, UserRole.CYBERSECURITY_ANALYST, organization),
                user(5L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L)))) {
            when(auth.authenticate("valid")).thenReturn(forbidden);
            mvc.perform(post(url).header("Authorization", "Bearer valid"))
                    .andExpect(status().isForbidden());
            assertEquals(initialStatus, campaign.getStatus());
            verify(repository, never()).save(any(Campaign.class));
        }

        when(auth.authenticate("valid")).thenReturn(analyst);
        mvc.perform(post(url).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk());
        CampaignStatus expected = switch (operation) {
            case "pause" -> CampaignStatus.PAUSED;
            case "complete" -> CampaignStatus.COMPLETED;
            default -> CampaignStatus.ACTIVE;
        };
        assertEquals(expected, campaign.getStatus());
        verify(repository).save(campaign);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = "CYBERSECURITY_MANAGER", mode = EnumSource.Mode.EXCLUDE)
    void restrictsMutationsToManagers(UserRole role) throws Exception {
        User actor = user(1L, role, new Organization(1L));
        when(auth.authenticate("valid")).thenReturn(actor);
        var requests = List.of(
                post("/campaigns").content("{}"), put("/campaigns/1").content("{}"), delete("/campaigns/1"));
        for (var request : requests) {
            mvc.perform(request.contentType("application/json").header("Authorization", "Bearer valid"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"CYBERSECURITY_ENGINEER", "EMPLOYEE"})
    void restrictsSummaryToManagersAndAnalysts(UserRole role) throws Exception {
        when(auth.authenticate("valid")).thenReturn(user(1L, role, new Organization(1L)));

        mvc.perform(get("/campaigns/1/summary").header("Authorization", "Bearer valid"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @Test
    void allowsOnlyTheAssignedAnalystToReadSummary() throws Exception {
        Campaign campaign = prepareCampaign();
        when(auth.authenticate("valid")).thenReturn(campaign.getAnalyst());
        mvc.perform(get("/campaigns/1/summary").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk());

        for (User otherAnalyst : List.of(
                user(4L, UserRole.CYBERSECURITY_ANALYST, campaign.getOrganization()),
                user(5L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L)))) {
            when(auth.authenticate("valid")).thenReturn(otherAnalyst);
            mvc.perform(get("/campaigns/1/summary").header("Authorization", "Bearer valid"))
                    .andExpect(status().isForbidden());
        }
    }
    private static final String CONFIGURATION =
            "{\"name\":\"Updated\",\"templateId\":1,\"analystId\":2,\"targetIds\":[2]}";

    private Campaign prepareCampaign() {
        Organization organization = new Organization(1L);
        User manager = user(1L, UserRole.CYBERSECURITY_MANAGER, organization);
        User analyst = user(2L, UserRole.CYBERSECURITY_ANALYST, organization);
        PhishingTemplate template = new PhishingTemplate(1L, "Template", null, null, null,
                null, null, null, null, manager);
        Campaign campaign = new Campaign("Original", template, manager, analyst, List.of());
        // As if loaded from the database; an update must keep this ID whatever the request body says.
        ReflectionTestUtils.setField(campaign, "id", 1L);
        when(auth.authenticate("valid")).thenReturn(manager);
        when(repository.findById(1L)).thenReturn(Optional.of(campaign));
        when(repository.findLockedById(1L)).thenReturn(Optional.of(campaign));
        when(repository.save(any(Campaign.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(context.getBean(TemplateRepo.class).findByIdAndCreatedBy_Organization_Id(1L, 1L)).thenReturn(Optional.of(template));
        when(context.getBean(UserRepo.class).findById(2L)).thenReturn(Optional.of(analyst));
        return campaign;
    }

    @Test
    void scopesListToOrganizationAndChecksReadAndDeleteAccess() throws Exception {
        Campaign campaign = prepareCampaign();
        when(repository.findAllByOrganization_Id(1L)).thenReturn(List.of(campaign));
        mvc.perform(get("/campaigns").header("Authorization", "Bearer valid")).andExpect(status().isOk());
        verify(repository).findAllByOrganization_Id(1L);
        verify(repository, never()).findAll();
        mvc.perform(get("/campaigns/1").header("Authorization", "Bearer valid")).andExpect(status().isOk());
        mvc.perform(get("/campaigns/1/summary").header("Authorization", "Bearer valid")).andExpect(status().isOk());

        User foreign = user(3L, UserRole.CYBERSECURITY_MANAGER, new Organization(2L));
        when(auth.authenticate("valid")).thenReturn(foreign);
        for (var request : List.of(get("/campaigns/1"), get("/campaigns/1/summary"),
                put("/campaigns/1").content(CONFIGURATION), delete("/campaigns/1"))) {
            mvc.perform(request.contentType("application/json").header("Authorization", "Bearer valid"))
                    .andExpect(status().isForbidden());
        }
        assertEquals("Original", campaign.getName());
        verify(repository, never()).save(any());
        verify(repository, never()).delete(any(Campaign.class));
    }

    @Test
    void creationUsesAuthenticatedCreatorAndUpdatePreservesOwnershipAndPathId() throws Exception {
        Campaign campaign = prepareCampaign();
        String spoofed = CONFIGURATION.substring(0, CONFIGURATION.length() - 1)
                + ",\"id\":99,\"createdBy\":{\"id\":99},\"organization\":{\"id\":99},\"status\":\"ACTIVE\"}";
        mvc.perform(post("/campaigns").contentType("application/json").content(spoofed)
                .header("Authorization", "Bearer valid")).andExpect(status().isOk());
        ArgumentCaptor<Campaign> saved = ArgumentCaptor.forClass(Campaign.class);
        verify(repository).save(saved.capture());
        assertNull(saved.getValue().getId());
        assertSame(campaign.getCreatedBy(), saved.getValue().getCreatedBy());
        assertEquals(campaign.getOrganization(), saved.getValue().getOrganization());
        assertEquals(CampaignStatus.DRAFT, saved.getValue().getStatus());
        clearInvocations(repository);

        mvc.perform(put("/campaigns/1").contentType("application/json").content(spoofed)
                .header("Authorization", "Bearer valid")).andExpect(status().isOk());
        verify(repository).save(campaign);
        assertEquals(1L, campaign.getId());
        assertEquals(1L, campaign.getCreatedBy().getId());
        assertEquals("Updated", campaign.getName());
        assertEquals(CampaignStatus.DRAFT, campaign.getStatus());
    }

    @Test
    void rejectsInvalidConfigurationAndStatusWithoutWrites() throws Exception {
        Campaign campaign = prepareCampaign();
        mvc.perform(post("/campaigns").contentType("application/json").content("{}")
                .header("Authorization", "Bearer valid")).andExpect(status().isBadRequest());
        mvc.perform(get("/campaigns/99").header("Authorization", "Bearer valid"))
                .andExpect(status().isNotFound());
        campaign.start(campaign.getAnalyst());
        for (var request : List.of(put("/campaigns/1").content(CONFIGURATION), delete("/campaigns/1"))) {
            mvc.perform(request.contentType("application/json").header("Authorization", "Bearer valid"))
                    .andExpect(status().isConflict());
        }
        assertEquals("Original", campaign.getName());
        verify(repository, never()).save(any());
        verify(repository, never()).delete(any(Campaign.class));
        campaign.pause(campaign.getAnalyst());
        mvc.perform(delete("/campaigns/1").header("Authorization", "Bearer valid"))
                .andExpect(status().isConflict());
        campaign.complete(campaign.getAnalyst());
        mvc.perform(delete("/campaigns/1").header("Authorization", "Bearer valid"))
                .andExpect(status().isConflict());
        verify(repository, never()).delete(campaign);
    }

    @Test
    void domainErrorsReturnJsonBodyWithReason() throws Exception {
        prepareCampaign();
        mvc.perform(get("/campaigns/99").header("Authorization", "Bearer valid"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Campaign not found"));
        mvc.perform(post("/campaigns").contentType("application/json").content("{}")
                        .header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Template ID is required"));
        when(auth.authenticate("valid")).thenReturn(user(9L, UserRole.CYBERSECURITY_MANAGER, new Organization(2L)));
        mvc.perform(get("/campaigns/1").header("Authorization", "Bearer valid"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("User must belong to the campaign organization"));
    }

    @Test
    void unexpectedStandardExceptionsAreNotReportedAsClientErrors() throws Exception {
        prepareCampaign();
        // Before the global handler, any IllegalStateException became a 409 and hid the bug.
        when(repository.findById(1L)).thenThrow(new IllegalStateException("Unexpected failure"));
        Exception failure = assertThrows(Exception.class, () -> mvc.perform(
                get("/campaigns/1").header("Authorization", "Bearer valid")));
        assertInstanceOf(IllegalStateException.class, failure.getCause());
    }

    @Test
    void sendRequiresAssignedAnalystAndQueuesWithoutChangingCampaignStatus() throws Exception {
        Campaign campaign = prepareCampaign();
        User analyst = campaign.getAnalyst();
        campaign.getTemplate().setSubject("Subject");
        campaign.getTemplate().setBodyHtml("<p>Body</p>");
        when(repository.findLockedById(1L)).thenReturn(Optional.of(campaign));
        when(context.getBean(GmailConnectionRepo.class).findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.of(
                new GmailConnection(campaign.getOrganization(), GmailConnectionPurpose.SENDER, "encrypted", "scope")));
        String url = "/campaigns/1/send";
        String body = "{\"sender\":\"sender@example.com\"}";
        mvc.perform(post(url).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for (User forbidden : List.of(campaign.getCreatedBy(),
                user(3L, UserRole.CYBERSECURITY_ENGINEER, campaign.getOrganization()),
                user(4L, UserRole.EMPLOYEE, campaign.getOrganization()),
                user(5L, UserRole.CYBERSECURITY_ANALYST, campaign.getOrganization()),
                user(2L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L)))) {
            when(auth.authenticate("valid")).thenReturn(forbidden);
            mvc.perform(post(url).contentType("application/json").content(body)
                    .header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
        }
        when(auth.authenticate("valid")).thenReturn(analyst);
        mvc.perform(post(url).contentType("application/json").content(body)
                .header("Authorization", "Bearer valid")).andExpect(status().isConflict());
        campaign.start(analyst);
        mvc.perform(post(url).contentType("application/json").content(body)
                .header("Authorization", "Bearer valid")).andExpect(status().isAccepted());
        assertEquals(CampaignStatus.ACTIVE, campaign.getStatus());
        mvc.perform(post(url).contentType("application/json").content("{}")
                .header("Authorization", "Bearer valid")).andExpect(status().isBadRequest());
        campaign.pause(analyst);
        mvc.perform(post(url).contentType("application/json").content(body)
                .header("Authorization", "Bearer valid")).andExpect(status().isConflict());
        verify(repository, never()).save(any());
    }

    @Test
    void deliveriesRequireAssignedAnalystAndReturnOnlyProgressFields() throws Exception {
        Campaign campaign = prepareCampaign();
        CampaignResultRepo results = context.getBean(CampaignResultRepo.class);
        CampaignResult result = mock(CampaignResult.class);
        when(result.getRecipientEmail()).thenReturn("recipient@example.com");
        when(result.getDeliveryStatus()).thenReturn(DeliveryStatus.PENDING);
        when(results.findAllByCampaign_Id(1L)).thenReturn(List.of(result));
        String url = "/campaigns/1/deliveries";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        for (User forbidden : List.of(campaign.getCreatedBy(),
                user(3L, UserRole.CYBERSECURITY_ENGINEER, campaign.getOrganization()),
                user(4L, UserRole.EMPLOYEE, campaign.getOrganization()),
                user(5L, UserRole.CYBERSECURITY_ANALYST, campaign.getOrganization()),
                user(2L, UserRole.CYBERSECURITY_ANALYST, new Organization(2L)))) {
            when(auth.authenticate("valid")).thenReturn(forbidden);
            mvc.perform(get(url).header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
        }
        verifyNoInteractions(results);
        when(auth.authenticate("valid")).thenReturn(campaign.getAnalyst());
        mvc.perform(get("/campaigns/99/deliveries").header("Authorization", "Bearer valid"))
                .andExpect(status().isNotFound());
        mvc.perform(get(url).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].recipient").value("recipient@example.com"))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].sentAt").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[0].length()").value(3));
        verify(results).findAllByCampaign_Id(1L);
        verifyNoMoreInteractions(results);
        verify(repository, never()).save(any());
    }

    private User user(Long id, UserRole role, Organization organization) {
        return new User(id, "Name", "Surname", "email", "hash", null, null, role, organization);
    }
}