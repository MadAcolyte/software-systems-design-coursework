package com.dev.backend.gmail;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.BearerAuthFilter;
import com.dev.backend.auth.SecurityConfig;
import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.context.annotation.Import;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GmailControllerTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private AuthService auth;
    private GmailOAuthService oauth;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        auth = context.getBean(AuthService.class);
        oauth = context.getBean(GmailOAuthService.class);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(FilterChainProxy.class)).build();
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    void engineerCanRequestAuthorizationUrlWithoutReturningCredentials() throws Exception {
        User engineer = user(UserRole.CYBERSECURITY_ENGINEER);
        when(auth.authenticate("valid")).thenReturn(engineer);
        when(oauth.startAuthorization(engineer, GmailConnectionPurpose.SENDER)).thenReturn("https://accounts.google.com/test?state=random");
        mvc.perform(post("/gmail/connection/authorize").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.authorizationUrl").value("https://accounts.google.com/test?state=random"))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
        verify(oauth).startAuthorization(engineer, GmailConnectionPurpose.SENDER);
    }

    @Test
    void engineerCanDisconnectAndOtherRolesCannot() throws Exception {
        User engineer = user(UserRole.CYBERSECURITY_ENGINEER);
        when(auth.authenticate("valid")).thenReturn(engineer);
        mvc.perform(delete("/gmail/connection").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk());
        verify(oauth).disconnect(engineer, GmailConnectionPurpose.SENDER);

        when(auth.authenticate("employee")).thenReturn(user(UserRole.EMPLOYEE));
        mvc.perform(delete("/gmail/connection").header("Authorization", "Bearer employee"))
                .andExpect(status().isForbidden());
        verifyNoMoreInteractions(oauth);
    }

    @Test
    void engineerSeesPerPurposeConnectionStatusWithoutCaching() throws Exception {
        User engineer = user(UserRole.CYBERSECURITY_ENGINEER);
        when(auth.authenticate("valid")).thenReturn(engineer);
        java.util.Map<GmailConnectionPurpose, Boolean> statuses =
                new java.util.EnumMap<>(GmailConnectionPurpose.class);
        statuses.put(GmailConnectionPurpose.SENDER, true);
        statuses.put(GmailConnectionPurpose.REPORTS, false);
        when(oauth.connectionStatus(engineer)).thenReturn(statuses);
        mvc.perform(get("/gmail/connection/status").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.sender").value(true))
                .andExpect(jsonPath("$.reports").value(false));
    }

    @Test
    void otherRolesCannotSeeConnectionStatus() throws Exception {
        when(auth.authenticate("employee")).thenReturn(user(UserRole.EMPLOYEE));
        mvc.perform(get("/gmail/connection/status").header("Authorization", "Bearer employee"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(oauth);
    }

    @Test
    void disconnectRequiresBearerAuthentication() throws Exception {
        mvc.perform(delete("/gmail/connection")).andExpect(status().isUnauthorized());
        verifyNoInteractions(oauth);
    }

    @Test
    void authorizationStartRequiresBearerAuthentication() throws Exception {
        mvc.perform(post("/gmail/connection/authorize")).andExpect(status().isUnauthorized());
        verifyNoInteractions(oauth);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = "CYBERSECURITY_ENGINEER", mode = EnumSource.Mode.EXCLUDE)
    void otherRolesCannotStartAuthorization(UserRole role) throws Exception {
        when(auth.authenticate("valid")).thenReturn(user(role));
        mvc.perform(post("/gmail/connection/authorize").header("Authorization", "Bearer valid"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(oauth);
    }

    @Test
    void callbackAcceptsBrowserRedirectWithoutBearerAndReturnsOnlyConfirmation() throws Exception {
        mvc.perform(get("/gmail/oauth/callback").param("code", "code").param("state", "state"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(content().string("Gmail connected. You can close this window."));
        verify(oauth).completeAuthorization("code", "state", null);
        verifyNoInteractions(auth);
    }

    @Test
    void callbackPassesDenialAndRejectsMissingStateThroughService() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gmail authorization failed."))
                .when(oauth).completeAuthorization(null, "state", "access_denied");
        mvc.perform(get("/gmail/oauth/callback").param("state", "state").param("error", "access_denied"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"));
        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gmail authorization failed."))
                .when(oauth).completeAuthorization(null, null, null);
        mvc.perform(get("/gmail/oauth/callback"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string("Gmail authorization failed."))
                .andExpect(result -> assertNull(result.getResponse().getErrorMessage()));
    }

    @Test
    void callbackExceptionDoesNotExposeOtherMethodsOrNeighboringRoutes() throws Exception {
        mvc.perform(post("/gmail/oauth/callback")).andExpect(status().isUnauthorized());
        mvc.perform(get("/gmail/oauth/callback/extra")).andExpect(status().isUnauthorized());
        mvc.perform(get("/gmail/connection/authorize")).andExpect(status().isUnauthorized());
        verifyNoInteractions(oauth);
    }

    private static User user(UserRole role) {
        return new User(1L, "Test", "User", "test@example.com", null, null, null, role, new Organization(1L));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestConfig {
        @Bean AuthService auth() { return mock(AuthService.class); }
        @Bean GmailOAuthService oauth() { return mock(GmailOAuthService.class); }
        @Bean BearerAuthFilter filter(AuthService auth) { return new BearerAuthFilter(auth); }
        @Bean GmailController controller(GmailOAuthService oauth) { return new GmailController(oauth); }
    }
}