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
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * The single place that talks to Gemini generateContent: endpoint, authentication, JSON shape and
 * error translation. Both the reply generator and the response validator ask the same model through it.
 * The HTTP transport is injected so the call can be exercised without reaching Google.
 */
@Component
class GeminiClient {
    private static final GsonFactory JSON = GsonFactory.getDefaultInstance();

    private final HttpTransport transport;
    private final String endpointBase;
    private final String apiKey;

    @Autowired
    GeminiClient(GeminiProperties properties) {
        this(properties, new NetHttpTransport());
    }

    GeminiClient(GeminiProperties properties, HttpTransport transport) {
        this.transport = transport;
        this.endpointBase = trimTrailingSlash(properties.getBaseUrl());
        this.apiKey = properties.getApiKey();
    }

    /**
     * @param model the Gemini model the calling organization chose
     * @return the stripped text of the model's first candidate; never null or blank
     * @throws AiReplyUnavailableException if Gemini could not be reached or returned no text
     */
    String generateText(String model, String systemInstruction, String userText) {
        requireApiKey();
        GeminiResponse response = call(model, GeminiRequest.from(systemInstruction, userText));
        return requireText(response);
    }

    private GeminiResponse call(String model, GeminiRequest body) {
        try {
            HttpRequest request = transport.createRequestFactory()
                    .buildPostRequest(generateContentUrl(model), new JsonHttpContent(JSON, body));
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

    private GenericUrl generateContentUrl(String model) {
        return new GenericUrl(endpointBase + "/models/" + model + ":generateContent");
    }

    private void requireApiKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new AiReplyUnavailableException("Gemini API key is not configured");
        }
    }

    private static String requireText(GeminiResponse response) {
        String text = response.firstText();
        if (text == null || text.isBlank()) {
            throw new AiReplyUnavailableException("Gemini returned no usable text");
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
