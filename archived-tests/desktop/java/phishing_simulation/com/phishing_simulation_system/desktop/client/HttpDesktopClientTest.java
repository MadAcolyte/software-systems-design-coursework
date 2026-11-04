package phishing_simulation.com.phishing_simulation_system.desktop.client;

import phishing_simulation.com.phishing_simulation_system.desktop.common.CampaignTime;

import com.sun.net.httpserver.*;
import org.junit.jupiter.api.*;
import phishing_simulation.com.phishing_simulation_system.desktop.api.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class HttpDesktopClientTest {
    private HttpServer server;
    private ExecutorService serverWorkers;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger serial = new AtomicInteger();
    private volatile String token = "token";
    private volatile int probeStatus = 200;
    private volatile boolean malformed;
    private volatile String probeBody;
    private volatile boolean csrfAlwaysInvalid;
    private volatile CountDownLatch slowGate;
    private volatile CountDownLatch slowStarted;
    private record Request(String method, String path, String cookie, String csrf, String contentType, String origin, String body) {}
    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serverWorkers = Executors.newCachedThreadPool();
        server.setExecutor(serverWorkers);
        server.createContext("/api/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            var headers = exchange.getRequestHeaders();
            requests.add(new Request(exchange.getRequestMethod(), path, headers.getFirst("Cookie"),
                    headers.getFirst("X-CSRF-Token"), headers.getFirst("Content-Type"), headers.getFirst("Origin"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            int status = 200;
            String body = "\"ok\"";
            if (path.equals("/api/session/login")) {
                exchange.getResponseHeaders().add("Set-Cookie", "JSESSIONID=session" + serial.incrementAndGet() + "; HttpOnly; Path=/");
                body = view();
            } else if (path.equals("/api/session")) {
                if (headers.getFirst("Cookie") == null) { status = 401; body = error("SESSION_EXPIRED"); }
                else body = view();
            } else if (path.equals("/api/slow")) {
                if (slowStarted != null) slowStarted.countDown();
                try { slowGate.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            } else if (!exchange.getRequestMethod().equals("GET")
                    && (csrfAlwaysInvalid || !token.equals(headers.getFirst("X-CSRF-Token")))) {
                status = 403;
                body = error("CSRF_INVALID");
            } else if (path.equals("/api/session/logout")) {
                status = 204;
                body = "";
            } else if (malformed) {
                status = probeStatus;
                body = "<html>proxy internal secret</html>";
            } else if (probeBody != null) {
                status = probeStatus;
                body = probeBody;
            } else if (probeStatus != 200) {
                status = probeStatus;
                body = error(status == 401 ? "SESSION_EXPIRED" : "FORBIDDEN");
            } else if (path.startsWith("/api/campaigns")) {
                String campaign = "{\"id\":12,\"name\":\"Wire draft\",\"status\":\"DRAFT\",\"templateId\":1,\"managerId\":1,\"analystId\":2,"
                        + "\"startsAt\":\"2030-07-10T06:00:00Z\",\"endsAt\":\"2030-07-10T14:00:00Z\",\"employeeIds\":[3]}";
                if (exchange.getRequestMethod().equals("DELETE")) { status = 204; body = ""; }
                else body = path.equals("/api/campaigns") && exchange.getRequestMethod().equals("GET") ? "[" + campaign + "]" : campaign;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            try {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, status == 204 ? -1 : bytes.length);
                if (status != 204) exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        server.start();
    }
    private String view() {
        return "{\"user\":{\"userId\":1,\"organizationId\":2,\"organizationCode\":\"a\",\"fullName\":\"Demo\",\"role\":\"CYBERSECURITY_MANAGER\"},\"csrfToken\":\"" + token + "\"}";
    }
    @Test void campaignWireProjectionAndUtcPayloadUseAuthenticatedTransport() throws Exception {
        try (var api = client()) {
            await(api.login("a", "manager", "secret"));
            CampaignDto[] rows = await(api.request("GET", "/api/campaigns", null, CampaignDto[].class));
            assertEquals(List.of(3L), rows[0].employeeIds());
            var local = CampaignTime.display(rows[0].startsAt());
            var input = new CampaignDto.Input("Wire draft", 1L, 2L,
                    CampaignTime.read(local.toLocalDate(), local.toLocalTime().toString()).toString(), rows[0].endsAt(), rows[0].employeeIds());
            CampaignDto created = await(api.request("POST", "/api/campaigns", input, CampaignDto.class));
            assertEquals(12, created.id());
            assertTrue(requests.getLast().body().contains("\"startsAt\":\"2030-07-10T06:00:00Z\""));
            assertTrue(requests.getLast().body().contains("\"employeeIds\":[3]"));
            assertEquals("token", requests.getLast().csrf());
            CampaignDto updated = await(api.request("PUT", "/api/campaigns/12", input, CampaignDto.class));
            assertEquals(created, updated);
            await(api.request("DELETE", "/api/campaigns/12", null, Void.class));
            assertTrue(requests.getLast().cookie().contains("session1"));
        }
    }
    private String error(String code) {
        return "{\"code\":\"" + code + "\",\"message\":\"Safe error\",\"fieldErrors\":{\"email\":\"Invalid\"},\"correlationId\":\"reference-1\"}";
    }
    private HttpDesktopClient client() { return client(Duration.ofSeconds(3)); }
    private HttpDesktopClient client(Duration timeout) {
        return HttpDesktopClientFactory.create(new HttpDesktopClientConfig(
                URI.create("http://localhost:" + server.getAddress().getPort()), Duration.ofSeconds(1), timeout));
    }
    private static <T> T await(CompletionStage<T> stage) throws Exception { return stage.toCompletableFuture().get(5, TimeUnit.SECONDS); }
    private static ApiException fails(CompletionStage<?> stage) {
        var failure = assertThrows(ExecutionException.class, () -> await(stage));
        return assertInstanceOf(ApiException.class, DesktopSession.unwrap(failure));
    }
    @AfterEach void stop() {
        if (slowGate != null) slowGate.countDown();
        server.stop(0);
        serverWorkers.shutdownNow();
    }
    @Test void loginFetchesCurrentSessionCookiesAreIndependentAndLogoutUsesCsrf() throws Exception {
        try (var a = client(); var b = client()) {
            var session = await(a.login("a", "mail@example.invalid", "p\"ass"));
            assertEquals("a", session.user().organizationCode());
            await(b.login("b", "mail@example.invalid", "secret"));
            assertNull(requests.get(0).cookie());
            assertTrue(requests.get(1).cookie().contains("session1"));
            assertNull(requests.get(2).cookie());
            assertTrue(requests.get(3).cookie().contains("session2"));
            assertTrue(requests.getFirst().body().contains("\"organizationCode\":\"a\""));
            assertTrue(requests.getFirst().body().contains("p\\\"ass"));
            assertEquals("application/json", requests.getFirst().contentType());
            assertNull(requests.getFirst().origin());
            await(a.logout());
            Request logout = requests.getLast();
            assertEquals("POST", logout.method());
            assertEquals("token", logout.csrf());
            assertTrue(logout.cookie().contains("session1"));
            assertEquals(401, fails(a.currentSession()).status());
            assertNotNull(await(b.currentSession()).user());
        }
    }
    @Test void csrfRefreshRetriesOnlyOnceAndPermissionErrorsDoNotRefresh() throws Exception {
        try (var client = client()) {
            await(client.login("a", "a", "secret"));
            token = "rotated";
            assertEquals("ok", await(client.request("POST", "/api/probe", Map.of("name", "value"), String.class)));
            var tail = requests.subList(2, requests.size());
            assertEquals(List.of("POST", "GET", "POST"), tail.stream().map(Request::method).toList());
            assertEquals("token", tail.getFirst().csrf());
            assertEquals("rotated", tail.getLast().csrf());
            int count = requests.size();
            probeStatus = 403;
            assertEquals("FORBIDDEN", fails(client.request("GET", "/api/probe", null, String.class)).code());
            assertEquals(count + 1, requests.size());
            assertNotNull(await(client.currentSession()).user());
            csrfAlwaysInvalid = true;
            count = requests.size();
            assertEquals("CSRF_INVALID", fails(client.request("POST", "/api/probe", null, String.class)).code());
            assertEquals(count + 3, requests.size());
        }
    }
    @Test void safeErrorsExpiryAndMalformedResponses() throws Exception {
        try (var client = client()) {
            await(client.login("a", "a", "secret"));
            probeStatus = 409;
            var conflict = fails(client.request("GET", "/api/probe", null, String.class));
            assertEquals(409, conflict.status());
            assertEquals(Map.of("email", "Invalid"), conflict.fieldErrors());
            assertEquals("reference-1", conflict.correlationId());
            malformed = true;
            assertFalse(fails(client.request("GET", "/api/probe", null, String.class)).getMessage().contains("secret"));
            probeStatus = 200;
            assertEquals("INVALID_RESPONSE", fails(client.request("GET", "/api/probe", null, SessionDto.class)).code());
            malformed = false;
            probeStatus = 401;
            assertEquals(401, fails(client.request("GET", "/api/probe", null, String.class)).status());
            assertEquals(401, fails(client.currentSession()).status());
            assertNull(requests.getLast().cookie());
        }
    }
    @Test void timeoutIsAsynchronousAndCloseStopsPendingWork() throws Exception {
        slowGate = new CountDownLatch(1);
        var client = client(Duration.ofMillis(200));
        var pending = client.request("GET", "/api/slow", null, String.class);
        assertFalse(pending.toCompletableFuture().isDone());
        var timeout = fails(pending);
        assertEquals("TIMEOUT", timeout.code());
        assertInstanceOf(java.net.http.HttpTimeoutException.class, timeout.getCause());
        var second = client.request("GET", "/api/slow", null, String.class);
        client.close();
        assertTrue(client.isClosed());
        assertTrue(second.toCompletableFuture().isDone());
        assertThrows(ExecutionException.class, () -> await(client.currentSession()));
    }
    @Test void invalidErrorFieldsUseSafeFallbackAndKeepHttpStatus() throws Exception {
        try (var client = client()) {
            probeStatus = 409;
            probeBody = """
                    {"code":"CONFLICT","message":"Internal secret","fieldErrors":{"email":null}}
                    """;
            var error = fails(client.request("GET", "/api/probe", null, String.class));
            assertEquals(409, error.status());
            assertEquals("HTTP_ERROR", error.code());
            assertTrue(error.fieldErrors().isEmpty());
            assertFalse(error.getMessage().contains("secret"));
        }
    }

    @Test void malformedSuccessRetainsParsingCause() throws Exception {
        try (var client = client()) {
            malformed = true;
            var error = fails(client.request("GET", "/api/probe", null, SessionDto.class));
            assertEquals("INVALID_RESPONSE", error.code());
            assertInstanceOf(com.google.gson.JsonParseException.class, error.getCause());
            assertFalse(error.getMessage().contains("secret"));
        }
    }

    @Test void invalidRequestArgumentsCompleteExceptionally() throws Exception {
        try (var client = client()) {
            assertThrows(ExecutionException.class,
                    () -> await(client.request("GET", null, null, String.class)));
            assertThrows(ExecutionException.class,
                    () -> await(client.request(null, "/api/probe", null, String.class)));
            assertThrows(ExecutionException.class,
                    () -> await(client.request("GET", "/api/probe", null, null)));
            assertTrue(requests.isEmpty());
        }
    }

    @Test void unavailableBackendAndExternalPathsFailClearly() throws Exception {
        int unused;
        try (var socket = new ServerSocket(0)) { unused = socket.getLocalPort(); }
        try (var client = HttpDesktopClientFactory.create(new HttpDesktopClientConfig(URI.create("http://localhost:" + unused), Duration.ofSeconds(1), Duration.ofSeconds(1)))) {
            var unavailable = fails(client.currentSession());
            assertEquals("UNAVAILABLE", unavailable.code());
            assertInstanceOf(IOException.class, unavailable.getCause());
            assertThrows(ExecutionException.class, () -> await(client.request("GET", "https://example.invalid/api/session", null, String.class)));
            assertThrows(ExecutionException.class, () -> await(client.request("GET", "/api/../other", null, String.class)));
        }
        assertThrows(IllegalArgumentException.class, () -> HttpDesktopClientFactory.create(new HttpDesktopClientConfig(URI.create("http://user:secret@localhost"), Duration.ofSeconds(1), Duration.ofSeconds(1))));
    }
    @Test void invalidRecordStructureBecomesAnApiFailureBeforeRendering() throws Exception {
        try (var client = client()) {
            for (String body : List.of("{}", "{\"items\":null}", "{\"items\":[null]}",
                    "{\"items\":[{\"id\":1,\"state\":\"SENT\",\"outcome\":\"FAILED\",\"sentAt\":\"bad date\"}]}")) {
                probeBody = body;
                assertEquals("INVALID_RESPONSE", fails(client.get("/api/probe",
                        phishing_simulation.com.phishing_simulation_system.desktop.api.ExecutionDto.Participants.class)).code());
            }
            probeBody = "[null]";
            assertEquals("INVALID_RESPONSE", fails(client.get("/api/probe", CampaignDto[].class)).code());
        }
    }

    @Test void cancelledReadsReleaseQueueCapacityAndWorkers() throws Exception {
        slowGate = new CountDownLatch(1);
        slowStarted = new CountDownLatch(2);
        try (var client = client(Duration.ofSeconds(4))) {
            var first = client.get("/api/slow", String.class).toCompletableFuture();
            var second = client.get("/api/slow", String.class).toCompletableFuture();
            assertTrue(slowStarted.await(2, TimeUnit.SECONDS));
            var queued = new ArrayList<CompletableFuture<String>>();
            for (int i=0; i<32; i++) queued.add(client.get("/api/queued", String.class).toCompletableFuture());
            assertEquals("BUSY", fails(client.get("/api/probe", String.class)).code());
            queued.forEach(request -> request.cancel(true));
            var current = client.get("/api/probe", String.class);
            first.cancel(true);
            second.cancel(true);
            assertEquals("ok", await(current));
            assertTrue(requests.stream().noneMatch(request -> request.path().equals("/api/queued")));
        } finally { slowGate.countDown(); }
    }

}
