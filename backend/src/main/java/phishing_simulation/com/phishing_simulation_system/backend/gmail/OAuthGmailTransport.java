package phishing_simulation.com.phishing_simulation_system.backend.gmail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Refresh-token OAuth with bounded calls, no redirects, no send retry, and no provider-body logging.
 */
public final class OAuthGmailTransport implements GmailTransport, GmailInboundTransport {
    private final HttpClient client;
    private final ObjectMapper json = new ObjectMapper();
    private final String clientId, clientSecret, refreshToken;
    private final Clock clock;
    private String accessToken;
    private Instant refreshAt = Instant.MIN;

    public OAuthGmailTransport(String clientId, String clientSecret, String refreshToken, Clock clock) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build(),
                clientId, clientSecret, refreshToken, clock);
    }

    OAuthGmailTransport(HttpClient client, String clientId, String clientSecret, String refreshToken, Clock clock) {
        this.client = Objects.requireNonNull(client);
        this.clientId = required(clientId);
        this.clientSecret = required(clientSecret);
        this.refreshToken = required(refreshToken);
        this.clock = clock;
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing Gmail OAuth configuration");
        return value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private synchronized String token() throws Exception {
        if (clock.instant().isBefore(refreshAt)) return accessToken;
        String form = "grant_type=refresh_token&client_id=" + encode(clientId) + "&client_secret=" + encode(clientSecret) + "&refresh_token=" + encode(refreshToken);
        var request = HttpRequest.newBuilder(URI.create("https://oauth2.googleapis.com/token")).timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (result.statusCode() != 200) throw new IOException("Gmail OAuth refresh failed");
        var value = json.readTree(result.body());
        accessToken = required(value.path("access_token").asText(null));
        refreshAt = clock.instant().plusSeconds(Math.max(1, value.path("expires_in").asLong(300) - 60));
        return accessToken;
    }

    private JsonNode call(String path, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("https://gmail.googleapis.com/gmail/v1/users/me/" + path))
                .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + token());
        if (body == null) builder.GET();
        else
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            if (Set.of(400, 401, 403, 404, 413, 422, 429).contains(status)) throw new GmailTransport.Rejected(status);
            throw new IOException("Gmail response did not establish acceptance");
        }
        return json.readTree(response.body());
    }

    @Override
    public String mailbox() throws Exception {
        return required(call("profile", null).path("emailAddress").asText(null));
    }

    @Override
    public Accepted send(byte[] mime, String threadId) throws Exception {
        Map<String, String> body = new HashMap<>();
        body.put("raw", Base64.getUrlEncoder().withoutPadding().encodeToString(mime));
        if (threadId != null) body.put("threadId", threadId);
        var result = call("messages/send", body);
        return new Accepted(required(result.path("id").asText(null)), required(result.path("threadId").asText(null)));
    }

    @Override
    public Observed fetch(String id) throws Exception {
        var result = call("messages/" + encode(id) + "?format=raw", null);
        Set<String> labels = new HashSet<>();
        result.path("labelIds").forEach(label -> labels.add(label.asText()));
        String actualId = required(result.path("id").asText(null));
        if (!id.equals(actualId) || !result.hasNonNull("raw"))
            throw new IOException("Incomplete Gmail message response");
        return new Observed(actualId, required(result.path("threadId").asText(null)), labels,
                Base64.getUrlDecoder().decode(result.path("raw").asText()));
    }

    @Override
    public List<Observed> findSent(String messageId) throws Exception {
        OutgoingMime.messageId(messageId);
        List<Observed> found = new ArrayList<>();
        String page = null;
        do {
            var result = call("messages?maxResults=100&q=" + encode("in:sent rfc822msgid:" + messageId)
                    + (page == null ? "" : "&pageToken=" + encode(page)), null);
            for (var item : result.path("messages")) found.add(fetch(required(item.path("id").asText(null))));
            page = result.path("nextPageToken").asText(null);
            if (found.size() > 1) break; // Multiple matches already require review.
        } while (page != null);
        return List.copyOf(found);
    }

    @Override
    public Page sync(String cursor) throws Exception {
        if (cursor == null || cursor.isBlank())
            return full(required(call("profile", null).path("historyId").asText(null)), null);
        if (cursor.startsWith("FULL:")) {
            String value = cursor.substring("FULL:".length());
            int separator = value.indexOf(':');
            if (separator < 1) throw new IllegalArgumentException("Invalid Gmail full-sync cursor");
            return full(value.substring(0, separator), value.substring(separator + 1));
        }
        if (!cursor.startsWith("HISTORY:")) throw new IllegalArgumentException("Invalid Gmail sync cursor");
        String value = cursor.substring("HISTORY:".length());
        int separator = value.indexOf(':');
        String historyId = separator < 0 ? value : value.substring(0, separator);
        String pageToken = separator < 0 ? null : value.substring(separator + 1);
        JsonNode result;
        try {
            result = call("history?startHistoryId=" + encode(historyId) + (pageToken == null ? "" : "&pageToken=" + encode(pageToken)) + "&historyTypes=messageAdded", null);
        } catch (GmailTransport.Rejected rejected) {
            if (rejected.status() == 404) throw new ExpiredGmailCursorException();
            throw rejected;
        }
        Set<String> ids = new LinkedHashSet<>();
        result.path("history").forEach(entry -> entry.path("messagesAdded").forEach(added -> ids.add(added.path("message").path("id").asText())));
        String nextPage = result.path("nextPageToken").asText(null);
        String nextHistory = required(result.path("historyId").asText(null));
        List<Observed> messages = new ArrayList<>();
        for (String id : ids) messages.add(fetch(required(id)));
        return new Page(nextPage == null ? "HISTORY:" + nextHistory : "HISTORY:" + historyId + ":" + nextPage,
                nextPage == null, messages);
    }

    private Page full(String historyId, String pageToken) throws Exception {
        // Keep the pre-scan anchor across every page so concurrent arrivals replay via history.
        // No INBOX filter: archived, spam and trash mail may contain relevant replies/reports.
        String path = "messages?maxResults=100&includeSpamTrash=true" + (pageToken == null ? "" : "&pageToken=" + encode(pageToken));
        JsonNode result = call(path, null);
        List<Observed> messages = new ArrayList<>();
        for (JsonNode message : result.path("messages")) messages.add(fetch(required(message.path("id").asText(null))));
        String next = result.path("nextPageToken").asText(null);
        return new Page(next == null ? "HISTORY:" + historyId : "FULL:" + historyId + ":" + next,
                next == null, messages);
    }
}
