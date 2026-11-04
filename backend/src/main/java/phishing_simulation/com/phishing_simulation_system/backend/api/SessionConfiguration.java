package phishing_simulation.com.phishing_simulation_system.backend.api;

import jakarta.servlet.SessionTrackingMode;
import org.springframework.boot.web.server.Cookie.SameSite;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.server.ConfigurableServletWebServerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration
public class SessionConfiguration {
    @Bean
    org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer errorJson() {
        return builder -> builder.mixIn(phishing_simulation.com.phishing_simulation_system.api.ApiError.class,
                ApiErrors.ErrorJson.class);
    }

    @Bean
    WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> sessionCookies(
            org.springframework.boot.autoconfigure.web.ServerProperties properties) {
        return factory -> {
            var session = properties.getServlet().getSession();
            session.getCookie().setHttpOnly(true);
            session.getCookie().setSameSite(SameSite.STRICT);
            session.getCookie().setPath("/");
            factory.setSession(session);
        };
    }

    @Bean
    org.springframework.boot.web.servlet.ServletContextInitializer cookieTrackingOnly() {
        return context -> context.setSessionTrackingModes(Set.of(SessionTrackingMode.COOKIE));
    }
}
