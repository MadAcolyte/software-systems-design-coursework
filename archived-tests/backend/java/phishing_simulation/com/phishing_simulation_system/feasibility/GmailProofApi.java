package phishing_simulation.com.phishing_simulation_system.feasibility;

import com.google.gson.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small explicitly invoked Gmail REST client, outside application composition. */
final class GmailProofApi implements GmailProofTransport {
    private final String token;
    GmailProofApi(String prefix) throws Exception {
        String form = "grant_type=refresh_token&client_id=" + encode(env("GMAIL_CLIENT_ID"))
                + "&client_secret=" + encode(env("GMAIL_CLIENT_SECRET"))
                + "&refresh_token=" + encode(env(prefix + "_REFRESH_TOKEN"));
        token = request("https://oauth2.googleapis.com/token", "POST", form,
                "application/x-www-form-urlencoded", null).get("access_token").getAsString();
    }
    static String env(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalStateException("BLOCKED live gate: missing " + key);
        return value;
    }
    static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    JsonObject call(String method, String path, JsonObject body) throws Exception {
        return request("https://gmail.googleapis.com/gmail/v1/users/me/" + path, method,
                body == null ? null : body.toString(), "application/json", token);
    }
    private static JsonObject request(String url, String method, String body, String type, String token) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(30000);
        connection.setRequestMethod(method);
        if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", type);
                try (OutputStream out = connection.getOutputStream()) { out.write(body.getBytes(StandardCharsets.UTF_8)); }
            }
            int status = connection.getResponseCode();
            // Never print provider error bodies: they may contain mailbox details or OAuth secrets.
            if (status < 200 || status >= 300)
                throw new IOException("BLOCKED live gate: provider HTTP " + status
                        + "; if this was a send, delivery is UNCERTAIN; do not resend");
            try (InputStream in = connection.getInputStream()) {
                return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } finally { connection.disconnect(); }
    }
    public String mailbox() throws Exception { return call("GET", "profile", null).get("emailAddress").getAsString(); }
    public byte[] raw(String id) throws Exception {
        return Base64.getUrlDecoder().decode(call("GET", "messages/" + encode(id) + "?format=raw", null)
                .get("raw").getAsString());
    }
    public JsonObject message(String id) throws Exception { return call("GET", "messages/" + encode(id) + "?format=metadata", null); }
    public JsonObject send(byte[] raw, String thread) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("raw", Base64.getUrlEncoder().withoutPadding().encodeToString(raw));
        if (thread != null) body.addProperty("threadId", thread);
        return call("POST", "messages/send", body);
    }
    public List<String> lookup(String rfcId) throws Exception {
        return list("in:sent rfc822msgid:" + rfcId);
    }
    public List<String> from(String address) throws Exception { return list("from:(" + address + ")"); }
    public List<String> threadMessages(String thread) throws Exception {
        JsonObject response = call("GET", "threads/" + encode(thread) + "?format=minimal", null);
        List<String> ids = new ArrayList<>();
        if (response.has("messages")) for (JsonElement item : response.getAsJsonArray("messages"))
            ids.add(item.getAsJsonObject().get("id").getAsString());
        return ids;
    }
    private List<String> list(String query) throws Exception {
        List<String> ids = new ArrayList<>();
        String page = "";
        do {
            JsonObject response = call("GET", "messages?includeSpamTrash=true&q="
                    + encode(query) + page, null);
            if (response.has("messages")) for (JsonElement item : response.getAsJsonArray("messages"))
                ids.add(item.getAsJsonObject().get("id").getAsString());
            page = response.has("nextPageToken") ? "&pageToken=" + encode(response.get("nextPageToken").getAsString()) : "";
        } while (!page.isEmpty());
        return ids;
    }
}
