package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.io.IOException;
import java.net.*;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import javax.net.ssl.*;
import static org.junit.jupiter.api.Assertions.*;

class OAuthGmailTransportTest {
    final RecordingClient http=new RecordingClient();
    OAuthGmailTransport transport() {
        return new OAuthGmailTransport(http,"client+id","secret&value","refresh token",Clock.fixed(Instant.EPOCH,ZoneOffset.UTC));
    }
    @Test void reconciliationUsesExactSentRfcLookupAndFetchesRawEvidence() throws Exception {
        http.bodies.put("/gmail/v1/users/me/messages","{\"messages\":[{\"id\":\"known-id\"}]}");
        http.bodies.put("/gmail/v1/users/me/messages/known-id","{\"id\":\"known-id\",\"threadId\":\"thread\",\"labelIds\":[\"SENT\"],\"raw\":\"aGVsbG8\"}");
        var found=transport().findSent("<stable@simulation.local>");
        assertEquals(1,found.size()); assertEquals("known-id",found.getFirst().id());
        assertEquals(Set.of("SENT"),found.getFirst().labels());
        assertEquals("in:sent rfc822msgid:<stable@simulation.local>",URLDecoder.decode(http.requests.get(1).uri().getRawQuery().split("q=")[1],StandardCharsets.UTF_8));
        assertEquals("GET",http.requests.get(1).method()); assertEquals("GET",http.requests.getLast().method());
    }
    @Test void emptyReconciliationSearchReturnsNoEvidence() throws Exception {
        http.bodies.put("/gmail/v1/users/me/messages","{}");
        assertTrue(transport().findSent("<stable@simulation.local>").isEmpty());
        assertEquals(2,http.requests.size());
    }
    @Test void oauthAndRawThreadRequestUseVerifiedRestContractWithoutSendRetry() throws Exception {
        var transport=transport();
        assertEquals("sender@example.invalid",transport.mailbox());
        byte[] raw={(byte)0xfb,(byte)0xff,13,10};
        assertEquals(new GmailTransport.Accepted("gmail-id","thread-id"),transport.send(raw,"thread-id"));
        assertEquals(3,http.requests.size());
        var oauth=http.requests.getFirst();
        assertEquals("https://oauth2.googleapis.com/token",oauth.uri().toString());
        assertEquals("grant_type=refresh_token&client_id=client%2Bid&client_secret=secret%26value&refresh_token=refresh+token",body(oauth));
        var send=http.requests.getLast();
        assertEquals("https://gmail.googleapis.com/gmail/v1/users/me/messages/send",send.uri().toString());
        assertEquals("Bearer access-token",send.headers().firstValue("Authorization").orElseThrow());
        assertEquals(Duration.ofSeconds(30),send.timeout().orElseThrow());
        var json=new ObjectMapper().readTree(body(send));
        assertArrayEquals(raw,Base64.getUrlDecoder().decode(json.path("raw").asText()));
        assertFalse(json.path("raw").asText().contains("=")); assertEquals("thread-id",json.path("threadId").asText());
        transport.mailbox(); assertEquals(4,http.requests.size(),"Cached access token is reused");
    }
    @ParameterizedTest @ValueSource(ints={400,401,403,404,413,422,429})
    void explicitRejectionsAreConfirmedFailuresWithoutRetry(int status) {
        http.sendStatus=status;
        assertThrows(GmailTransport.Rejected.class,() -> transport().send(new byte[]{1},null));
        assertEquals(2,http.requests.size());
    }
    @ParameterizedTest @ValueSource(ints={408,500,502,503})
    void ambiguousHttpResponsesAreNeverClassifiedAsConfirmedRejections(int status) {
        http.sendStatus=status;
        assertThrows(IOException.class,() -> transport().send(new byte[]{1},null));
        assertEquals(2,http.requests.size());
    }
    private static String body(HttpRequest request) throws Exception {
        var bytes=new java.io.ByteArrayOutputStream();
        var complete=new CompletableFuture<Void>();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            public void onNext(ByteBuffer buffer) { byte[] data=new byte[buffer.remaining()]; buffer.get(data); bytes.writeBytes(data); }
            public void onError(Throwable error) { complete.completeExceptionally(error); }
            public void onComplete() { complete.complete(null); }
        });
        complete.get(1,TimeUnit.SECONDS); return bytes.toString(StandardCharsets.UTF_8);
    }
    static class RecordingClient extends HttpClient {
        final List<HttpRequest> requests=new ArrayList<>();
        int sendStatus=200;
        final Map<String,String> bodies = new HashMap<>();
        final Map<String,Integer> statuses = new HashMap<>();
        @SuppressWarnings("unchecked")
        @Override public <T> HttpResponse<T> send(HttpRequest request,HttpResponse.BodyHandler<T> handler) {
            requests.add(request);
            boolean send=request.uri().getPath().endsWith("messages/send");
            int status=statuses.getOrDefault(request.uri().getPath(),send ? sendStatus : 200);
            String body=request.uri().getHost().equals("oauth2.googleapis.com") ? "{\"access_token\":\"access-token\",\"expires_in\":3600}"
                    : send ? "{\"id\":\"gmail-id\",\"threadId\":\"thread-id\"}" : "{\"emailAddress\":\"sender@example.invalid\"}";
            body = bodies.getOrDefault(request.uri().getPath(),body);
            final String responseBody = body;
            return new HttpResponse<>() {
                public int statusCode() { return status; }
                public HttpRequest request() { return request; }
                public Optional<HttpResponse<T>> previousResponse() { return Optional.empty(); }
                public HttpHeaders headers() { return HttpHeaders.of(Map.of(),(a,b) -> true); }
                public T body() { return (T)responseBody; }
                public Optional<SSLSession> sslSession() { return Optional.empty(); }
                public URI uri() { return request.uri(); }
                public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
            };
        }
        public Optional<CookieHandler> cookieHandler() { return Optional.empty(); }
        public Optional<Duration> connectTimeout() { return Optional.empty(); }
        public Redirect followRedirects() { return Redirect.NEVER; }
        public Optional<ProxySelector> proxy() { return Optional.empty(); }
        public SSLContext sslContext() { try { return SSLContext.getDefault(); } catch (Exception e) { throw new RuntimeException(e); } }
        public SSLParameters sslParameters() { return new SSLParameters(); }
        public Optional<Authenticator> authenticator() { return Optional.empty(); }
        public Version version() { return Version.HTTP_1_1; }
        public Optional<Executor> executor() { return Optional.empty(); }
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest r,HttpResponse.BodyHandler<T> h) { throw new UnsupportedOperationException(); }
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest r,HttpResponse.BodyHandler<T> h,HttpResponse.PushPromiseHandler<T> p) { throw new UnsupportedOperationException(); }
    }
}
