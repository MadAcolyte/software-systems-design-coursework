package com.dev.backend.ai;

import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpResponse;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.http.json.JsonHttpContent;
import com.google.api.client.json.GenericJson;
import com.google.api.client.json.gson.GsonFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;

/**
 * Asks Google Gemini for the next persuasive reply. Isolates every Gemini detail: endpoint,
 * authentication, JSON shape and error translation. The HTTP transport is injected so the call
 * can be exercised without reaching Google.
 */
@Service
public class GeminiReplyGenerator implements AiReplyGenerator {
    private static final GsonFactory JSON = GsonFactory.getDefaultInstance();

    private final HttpTransport transport;
    private final String endpointBase;
    private final String model;
    private final String apiKey;

    @Autowired
    public GeminiReplyGenerator(GeminiProperties properties) {
        this(properties, new NetHttpTransport());
    }

    GeminiReplyGenerator(GeminiProperties properties, HttpTransport transport) {
        this.transport = transport;
        this.endpointBase = trimTrailingSlash(properties.getBaseUrl());
        this.model = properties.getModel();
        this.apiKey = properties.getApiKey();
    }

    @Override
    public String composeReply(PersuasionContext context) {
        requireApiKey();
        GeminiRequest body = GeminiRequest.from(
                PersuasionPrompt.systemInstruction(context),
                PersuasionPrompt.conversation(context));
        return requireReplyText(call(body));
    }

    private GeminiResponse call(GeminiRequest body) {
        try {
            HttpRequest request = transport.createRequestFactory()
                    .buildPostRequest(generateContentUrl(), new JsonHttpContent(JSON, body));
            request.getHeaders().set("x-goog-api-key", apiKey);
            applyRequestSettings(request);

            HttpResponse response = request.execute();
            try {
                GenericJson parsed = JSON.createJsonParser(response.parseAsString()).parse(GenericJson.class);
                return new GeminiResponse(parsed);
            } finally {
                response.disconnect();
            }
        } catch (HttpResponseException exception) {
            // The provider's body can echo the prompt or key; keep only the status code.
            throw new AiReplyUnavailableException("Gemini request failed (HTTP " + exception.getStatusCode() + ")");
        } catch (IOException exception) {
            throw new AiReplyUnavailableException("Gemini request failed (" + exception.getClass().getSimpleName() + ")");
        }
    }

    private GenericUrl generateContentUrl() {
        return new GenericUrl(endpointBase + "/models/" + model + ":generateContent");
    }

    private void requireApiKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new AiReplyUnavailableException("Gemini API key is not configured");
        }
    }

    private static String requireReplyText(GeminiResponse response) {
        String text = response.firstText();
        if (text == null || text.isBlank()) {
            throw new AiReplyUnavailableException("Gemini returned no usable reply");
        }
        return text.strip();
    }

    private static void applyRequestSettings(HttpRequest request) {
        request.setConnectTimeout(5000);
        request.setReadTimeout(20000);
        request.setNumberOfRetries(0);
        request.setLoggingEnabled(false);
        request.setCurlLoggingEnabled(false);
    }

    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("Gemini base URL is required");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
