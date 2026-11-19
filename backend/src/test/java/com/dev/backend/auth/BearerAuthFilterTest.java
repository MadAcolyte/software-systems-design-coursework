package com.dev.backend.auth;

import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import org.springframework.security.core.context.SecurityContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BearerAuthFilterTest {
    private final AuthService auth = mock(AuthService.class);
    private final BearerAuthFilter filter = new BearerAuthFilter(auth);

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "Bearer", "Bearer ", "Basic token", "Bearer\ttoken"})
    void rejectsMissingOrMalformedAuthorization(String header) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
        if (header != null) {
            request.addHeader("Authorization", header);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> fail("Must not reach endpoint"));
        assertEquals(401, response.getStatus());
        assertEquals("Bearer", response.getHeader("WWW-Authenticate"));
        assertEquals("{\"error\":\"Authentication required\"}", response.getContentAsString());
        verifyNoInteractions(auth);
    }

    @Test
    void postLoginBypassesAuthenticationButGetLoginRemainsProtected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/backend/auth/login");
        request.setContextPath("/backend");
        FilterChain chain = mock(FilterChain.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(request, response);
        verifyNoInteractions(auth);

        request = new MockHttpServletRequest("GET", "/backend/auth/login");
        request.setContextPath("/backend");
        filter.doFilter(request, response, (req, res) -> fail("GET login is protected"));
        assertEquals(401, response.getStatus());
    }

    @Test
    void preservesHeaderLengthBoundaryAndCaseInsensitiveScheme() throws Exception {
        User user = new User(1L, null, null, null, null, null, null, null);
        String token = "x".repeat(249);
        when(auth.authenticate(token)).thenReturn(user);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
        request.addHeader("Authorization", "bEaReR " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(request, response, chain);
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertSame(user, request.getAttribute(BearerAuthFilter.USER_ATTRIBUTE));
        assertEquals(token, request.getAttribute(BearerAuthFilter.TOKEN_ATTRIBUTE));
        verify(chain).doFilter(any(), same(response));

        clearInvocations(auth);
        request = new MockHttpServletRequest("GET", "/users");
        request.addHeader("Authorization", "Bearer " + token + "x");
        response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> fail("Header exceeds limit"));
        assertEquals(401, response.getStatus());
        verifyNoInteractions(auth);
    }

    @Test
    void rejectsInvalidTokenWithoutPublishingIdentity() throws Exception {
        when(auth.authenticate("invalid")).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
        request.addHeader("Authorization", "Bearer invalid");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> fail("Must not reach endpoint"));
        assertEquals(401, response.getStatus());
        assertNull(request.getAttribute(BearerAuthFilter.USER_ATTRIBUTE));
    }

    @Test
    void downstreamErrorsAreNotConvertedToAuthenticationFailures() {
        User user = new User(1L, null, null, null, null, null, null, null);
        when(auth.authenticate("valid")).thenReturn(user);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
        request.addHeader("Authorization", "Bearer valid");
        ResponseStatusException failure = new ResponseStatusException(HttpStatus.NOT_FOUND);
        assertSame(failure, assertThrows(ResponseStatusException.class,
                () -> filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                    throw failure;
                })));
    }
    @Test
    void publishesVerifiedIdentityAndClearsContextAfterFailure() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(user.getRole()).thenReturn(UserRole.CYBERSECURITY_ANALYST);
        when(auth.authenticate("valid")).thenReturn(user);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/campaigns/1/start");
        request.addHeader("Authorization", "Bearer valid");
        assertThrows(ServletException.class, () -> filter.doFilter(request,
                new MockHttpServletResponse(), (req, res) -> {
                    var authentication = SecurityContextHolder.getContext().getAuthentication();
                    assertTrue(authentication.isAuthenticated());
                    assertSame(user, authentication.getPrincipal());
                    assertTrue(authentication.getAuthorities().stream().anyMatch(
                            authority -> authority.getAuthority().equals("CYBERSECURITY_ANALYST")));
                    throw new ServletException("Downstream failure");
                }));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void publishesVerifiedUserAndExactAuthorityWithoutLeakingIntoNextRequest(UserRole role) throws Exception {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);
        when(user.getRole()).thenReturn(role);
        when(auth.authenticate("valid")).thenReturn(user);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/me");
        request.addHeader("Authorization", "Bearer valid");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            assertTrue(authentication.isAuthenticated());
            assertSame(user, authentication.getPrincipal());
            assertNull(authentication.getCredentials());
            assertEquals(List.of(role.name()), authentication.getAuthorities().stream()
                    .map(authority -> authority.getAuthority()).toList());
            assertSame(user, req.getAttribute(BearerAuthFilter.USER_ATTRIBUTE));
            assertEquals("valid", req.getAttribute(BearerAuthFilter.TOKEN_ATTRIBUTE));
        });
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/auth/me"), response,
                (req, res) -> fail("The next request must provide its own token"));
        assertEquals(401, response.getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void onlyExactGetCallbackBypassesAuthenticationIncludingContextPath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/backend/gmail/oauth/callback");
        request.setContextPath("/backend");
        FilterChain chain = mock(FilterChain.class);
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        verify(chain).doFilter(same(request), any());
        verifyNoInteractions(auth);

        for (String path : List.of("/backend/gmail/oauth/callback/extra", "/backend/gmail/oauth/callback/")) {
            MockHttpServletRequest protectedRequest = new MockHttpServletRequest("GET", path);
            protectedRequest.setContextPath("/backend");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(protectedRequest, response, (req, res) -> fail("Must remain protected"));
            assertEquals(401, response.getStatus());
        }
    }
}
