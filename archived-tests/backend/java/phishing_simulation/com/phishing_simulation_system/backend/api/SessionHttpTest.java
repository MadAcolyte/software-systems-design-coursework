package phishing_simulation.com.phishing_simulation_system.backend.api;

import phishing_simulation.com.phishing_simulation_system.service.auth.ActorContext;
import phishing_simulation.com.phishing_simulation_system.service.auth.PasswordHasher;
import phishing_simulation.com.phishing_simulation_system.service.exception.ResourceNotFoundException;

import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.*;
import org.springframework.web.bind.annotation.*;
import phishing_simulation.com.phishing_simulation_system.backend.BackendApplication;
import phishing_simulation.com.phishing_simulation_system.domain.identity.*;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.*;
import phishing_simulation.com.phishing_simulation_system.support.TwoOrganizationFixture;
import java.net.*;
import java.net.http.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class SessionHttpTest {
    static TwoOrganizationFixture data;
    static ConfigurableApplicationContext app;
    static String base;
    static final ObjectMapper JSON = new ObjectMapper();
    @BeforeAll static void start() {
        data = new TwoOrganizationFixture();
        SpringApplication launcher = new SpringApplication(BackendApplication.class);
        launcher.addInitializers(context -> context.getBeanFactory().registerSingleton("entityManagerFactory", data.factory));
        app = launcher.run("--server.port=0", "--spring.main.banner-mode=off", "--logging.level.root=WARN");
        base = "http://localhost:" + app.getEnvironment().getProperty("local.server.port");
    }
    @AfterAll static void close() { if (app != null) app.close(); if (data != null) data.close(); }
    @Configuration(proxyBeanMethods = false)
    static class FixedTime {
        @Bean @Primary java.time.Clock authenticationClock() {
            return java.time.Clock.fixed(TwoOrganizationFixture.NOW.plusSeconds(60), java.time.ZoneOffset.UTC);
        }
    }
    @RestController
    static class Probe {
        final JpaOrganizationRepository repository;
        Probe(EntityManagerFactory factory) { repository = new JpaOrganizationRepository(new JpaUnitOfWork(factory)); }
        @PostMapping("/api/probe/manager")
        Map<String,Long> manager(@RequestAttribute(SessionFilter.ACTOR) ActorContext actor, @RequestBody Map<String,Object> ignored) {
            repository.read(actor.organizationId(), s -> s.requireActor(actor, UserRole.CYBERSECURITY_MANAGER));
            return Map.of("organizationId", actor.organizationId());
        }
        @GetMapping("/api/probe/missing") void missing() { throw new ResourceNotFoundException(); }
        @PostMapping("/api/probe/conflict") void conflict() { throw new IllegalStateException("private detail"); }
        @GetMapping("/api/probe/expire") void expire(HttpServletRequest request) { request.getSession(false).setMaxInactiveInterval(1); }
    }
    static class Client {
        final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();
        String csrf;
        HttpResponse<String> call(String method, String path, String body, String token, String... headers) throws Exception {
            var request = HttpRequest.newBuilder(URI.create(base + path)).header("Content-Type", "application/json");
            if (token != null) request.header("X-CSRF-Token", token);
            for (int i=0; i<headers.length; i+=2) request.header(headers[i], headers[i+1]);
            return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }
        JsonNode login(String org, String who) throws Exception {
            var response = call("POST", "/api/session/login", credentials(org, who, "fixture-password"), null);
            assertEquals(200, response.statusCode(), response.body());
            var body = JSON.readTree(response.body()); csrf = body.get("csrfToken").asText();
            assertFalse(response.body().contains("password")); assertFalse(response.body().contains("email"));
            return body.get("user");
        }
        String cookie() { return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("JSESSIONID")).findFirst().orElseThrow().getValue(); }
    }
    static String credentials(String org, String who, String password) throws Exception {
        return JSON.writeValueAsString(Map.of("organizationCode", org, "email", who + "@" + org + ".example.invalid", "password", password));
    }
    static JsonNode error(HttpResponse<String> response, int status, String code) throws Exception {
        assertEquals(status, response.statusCode(), response.body());
        JsonNode json = JSON.readTree(response.body());
        assertEquals(code, json.get("code").asText());
        assertFalse(json.get("message").asText().contains("private detail"));
        assertEquals(response.headers().firstValue("X-Correlation-ID").orElseThrow(), json.get("correlationId").asText());
        assertFalse(response.body().contains("passwordHash"));
        return json;
    }
    @Test void independentSessionsRotationAndTenantAuthority() throws Exception {
        Client a = new Client(), b = new Client();
        JsonNode userA = a.login("a", "manager"), userB = b.login("b", "manager");
        assertNotEquals(userA.get("organizationId"), userB.get("organizationId"));
        assertNotEquals(a.cookie(), b.cookie());
        error(a.call("POST", "/api/session/logout", "{}", b.csrf), 403, "CSRF_INVALID");
        var forged = a.call("POST", "/api/probe/manager", "{\"organizationId\":" + userB.get("organizationId") + "}", a.csrf, "X-Organization-Id", userB.get("organizationId").asText());
        assertEquals(200, forged.statusCode());
        assertEquals(userA.get("organizationId"), JSON.readTree(forged.body()).get("organizationId"));
        String old = a.cookie(), oldToken = a.csrf;
        a.login("a", "manager");
        assertNotEquals(old, a.cookie());
        error(a.call("POST", "/api/session/logout", "{}", oldToken), 403, "CSRF_INVALID");
        var raw = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base+"/api/session"))
                .header("Cookie", "JSESSIONID="+old).build(), HttpResponse.BodyHandlers.ofString());
        error(raw, 401, "SESSION_EXPIRED");
        assertEquals(204, a.call("POST", "/api/session/logout", "{}", a.csrf).statusCode());
        error(a.call("GET", "/api/session", null, null), 401, "SESSION_EXPIRED");
        assertEquals(200, b.call("GET", "/api/session", null, null).statusCode());
    }
    @Test void errorsAndCsrfOverHttp() throws Exception {
        Client c = new Client();
        error(c.call("GET", "/api/session", null, null), 401, "SESSION_EXPIRED");
        error(c.call("GET", "/api;ignored/session", null, null), 401, "SESSION_EXPIRED");
        Client invalidCookie = new Client();
        invalidCookie.cookies.getCookieStore().add(URI.create(base), new HttpCookie("JSESSIONID", "invalid-session"));
        error(invalidCookie.call("GET", "/api/session", null, null), 401, "SESSION_EXPIRED");
        error(c.call("POST", "/api/session/login", "{", null), 400, "INVALID_REQUEST");
        var invalid = error(c.call("POST", "/api/session/login", "{}", null), 400, "INVALID_FIELDS");
        assertEquals(3, invalid.get("fieldErrors").size());
        error(c.call("POST", "/api/session/login", credentials("a","manager","wrong"), null), 401, "INVALID_CREDENTIALS");
        error(c.call("POST", "/api/session/login", credentials("unknown","manager","fixture-password"), null), 401, "INVALID_CREDENTIALS");
        error(c.call("POST", "/api/session/login", credentials("a","manager","fixture-password"), null, "Origin", "https://other.invalid"),403,"ORIGIN_FORBIDDEN");
        c.login("a","analyst");
        error(c.call("POST", "/api/session/logout", "{}", null),403,"CSRF_INVALID");
        error(c.call("POST", "/api/session/logout", "{}", "wrong"),403,"CSRF_INVALID");
        error(c.call("POST", "/api/probe/manager", "{}", c.csrf),403,"FORBIDDEN");
        error(c.call("GET", "/api/probe/missing", null, null),404,"NOT_FOUND");
        error(c.call("GET", "/api/nonexistent", null, null),404,"NOT_FOUND");
        error(c.call("POST", "/api/probe/conflict", "{}", c.csrf),409,"CONFLICT");
        var readiness = c.call("GET", "/ready", null, null);
        assertEquals(200, readiness.statusCode());
        assertEquals("UP", JSON.readTree(readiness.body()).get("status").asText());
        assertEquals(Long.toString(ProcessHandle.current().pid()), JSON.readTree(readiness.body()).get("pid").asText());
        Client fresh = new Client(); fresh.login("a","manager");
        var login = fresh.call("POST", "/api/session/login", credentials("a","manager","fixture-password"), null);
        String cookie = login.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(cookie.contains("HttpOnly")); assertTrue(cookie.contains("SameSite=Strict"));
        assertTrue(cookie.contains("Path=/"));
    }
    @Test void sameEmailIsResolvedOnlyWithinLoginOrganization() throws Exception {
        var work = new JpaUnitOfWork(data.factory);
        work.inTransaction(em -> {
            for (String code : List.of("a", "b")) {
                Organization organization = em.createQuery("from Organization where code = :code", Organization.class)
                        .setParameter("code", code).getSingleResult();
                User user = new User(organization, "Shared", code, "shared@example.invalid",
                        new PasswordHasher().hash(("password-" + code).toCharArray()), UserRole.CYBERSECURITY_MANAGER,
                        TwoOrganizationFixture.NOW, AccountStatus.ACTIVE);
                user.verifyEmail(TwoOrganizationFixture.NOW); em.persist(user);
            }
            return null;
        });
        Client c = new Client();
        String wrong = JSON.writeValueAsString(Map.of("organizationCode", "b", "email", "shared@example.invalid", "password", "password-a"));
        error(c.call("POST", "/api/session/login", wrong, null), 401, "INVALID_CREDENTIALS");
        String right = JSON.writeValueAsString(Map.of("organizationCode", " A ", "email", " SHARED@example.invalid ", "password", "password-a"));
        var response = c.call("POST", "/api/session/login", right, null);
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("a", JSON.readTree(response.body()).get("user").get("organizationCode").asText());
    }
    @Test void disabledUnverifiedAndRevokedAccountsAreAudited() throws Exception {
        Client c = new Client(); c.login("b","analyst");
        var work = new JpaUnitOfWork(data.factory);
        try {
            work.inTransaction(em -> { em.createQuery("update User u set u.accountStatus = :status where u.email = :email")
                    .setParameter("status",AccountStatus.DISABLED).setParameter("email","analyst@b.example.invalid").executeUpdate(); return null; });
            error(c.call("GET", "/api/session", null, null),401,"SESSION_EXPIRED");
            error(c.call("POST", "/api/session/login",credentials("b","analyst","fixture-password"),null),401,"ACCOUNT_BLOCKED");
            work.inTransaction(em -> { em.createQuery("update User u set u.accountStatus = :status, u.emailVerifiedAt = null where u.email = :email")
                    .setParameter("status",AccountStatus.PENDING_VERIFICATION).setParameter("email","analyst@b.example.invalid").executeUpdate(); return null; });
            error(c.call("POST", "/api/session/login",credentials("b","analyst","fixture-password"),null),401,"EMAIL_NOT_VERIFIED");
            assertTrue(work.read(em -> em.createQuery("select count(a) from LoginAttempt a where a.loginResult = :result",Long.class)
                    .setParameter("result",LoginResult.EMAIL_NOT_VERIFIED).getSingleResult()) > 0);
        } finally {
            work.inTransaction(em -> { em.createQuery("update User u set u.accountStatus = :status, u.emailVerifiedAt = :now where u.email = :email")
                    .setParameter("status",AccountStatus.ACTIVE).setParameter("now",TwoOrganizationFixture.NOW)
                    .setParameter("email","analyst@b.example.invalid").executeUpdate(); return null; });
        }
    }
    @Test void expiredCookieIsRejected() throws Exception {
        Client c = new Client(); c.login("a","manager");
        assertEquals(200,c.call("GET","/api/probe/expire",null,null).statusCode());
        Thread.sleep(1500);
        error(c.call("GET","/api/session",null,null),401,"SESSION_EXPIRED");
    }
}
