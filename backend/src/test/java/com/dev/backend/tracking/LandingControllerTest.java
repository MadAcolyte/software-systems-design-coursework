package com.dev.backend.tracking;

import com.dev.backend.auth.AuthService;
import com.dev.backend.auth.BearerAuthFilter;
import com.dev.backend.auth.SecurityConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LandingControllerTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private ClickTrackingService clickTracking;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        clickTracking = context.getBean(ClickTrackingService.class);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(FilterChainProxy.class)).build();
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    void landingIsPublicRecordsTheClickAndReturnsTheAwarenessPage() throws Exception {
        mvc.perform(get("/landing/abc123"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(containsString("This was a phishing test")));
        verify(clickTracking).recordClick("abc123");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestConfig {
        @Bean
        AuthService auth() {
            return mock(AuthService.class);
        }

        @Bean
        BearerAuthFilter filter(AuthService auth) {
            return new BearerAuthFilter(auth);
        }

        @Bean
        ClickTrackingService clickTracking() {
            return mock(ClickTrackingService.class);
        }

        @Bean
        LandingController controller(ClickTrackingService clickTracking) {
            return new LandingController(clickTracking);
        }
    }
}
