package com.dev.backend.ai;

import com.google.api.client.json.GenericJson;

import java.util.List;
import java.util.Map;

/**
 * A parsed Gemini reply, read generically to stay tolerant of the many optional fields the API adds.
 * Exposes only what we use: the text of the first candidate's first part.
 */
class GeminiResponse {
    private final GenericJson json;

    GeminiResponse(GenericJson json) {
        this.json = json;
    }

    /** @return the reply text, or null if the response carried no candidate text. */
    String firstText() {
        Map<?, ?> candidate = firstOf(json == null ? null : json.get("candidates"));
        Map<?, ?> content = asMap(candidate == null ? null : candidate.get("content"));
        Map<?, ?> part = firstOf(content == null ? null : content.get("parts"));
        Object text = part == null ? null : part.get("text");
        return text == null ? null : text.toString();
    }

    private static Map<?, ?> firstOf(Object value) {
        if (value instanceof List<?> list && !list.isEmpty()) {
            return asMap(list.get(0));
        }
        return null;
    }

    private static Map<?, ?> asMap(Object value) {
        return value instanceof Map<?, ?> map ? map : null;
    }
}
