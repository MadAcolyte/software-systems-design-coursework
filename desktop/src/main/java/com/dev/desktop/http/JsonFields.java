package com.dev.desktop.http;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Reads optional fields and lists from backend JSON; malformed data becomes an {@link ApiException}. */
public final class JsonFields {
    private JsonFields() {
    }

    public static JsonNode requireArray(JsonNode node) throws ApiException {
        if (node == null || !node.isArray()) {
            throw new ApiException(ApiErrorMessages.INVALID_RESPONSE);
        }
        return node;
    }

    /** @return the text, or null when the field is missing or JSON null */
    public static String textOrNull(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        return isAbsent(value) ? null : value.asText();
    }

    /** @return the ISO-8601 instant, or null when the field is missing or JSON null */
    public static Instant instantOrNull(JsonNode parent, String field) throws ApiException {
        JsonNode value = parent.path(field);
        if (isAbsent(value)) {
            return null;
        }
        try {
            return Instant.parse(value.asText());
        } catch (DateTimeParseException exception) {
            throw new ApiException(ApiErrorMessages.INVALID_RESPONSE);
        }
    }

    private static boolean isAbsent(JsonNode value) {
        return value.isNull() || value.isMissingNode();
    }
}
