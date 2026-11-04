package phishing_simulation.com.phishing_simulation_system.desktop.client;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import phishing_simulation.com.phishing_simulation_system.desktop.api.ApiException;

import java.net.http.HttpResponse;
import java.util.Map;

final class JsonResponseDecoder {
    private final Gson json;

    JsonResponseDecoder(Gson json) {
        this.json = json;
    }

    <T> T decodeResponse(HttpResponse<String> response, Class<T> responseType) {
        if (responseType == Void.class) {
            return null;
        }
        try {
            JsonElement document = JsonParser.parseString(response.body());
            validateShape(document, responseType);
            T value = json.fromJson(document, responseType);
            if (value == null) {
                throw new JsonParseException("Empty response");
            }
            if (value instanceof Object[] items) {
                for (Object item : items) if (item == null) throw new JsonParseException("Null response item");
            }
            return value;
        } catch (RuntimeException cause) {
            throw new ApiException(0, "INVALID_RESPONSE",
                    "The backend returned an invalid response.", Map.of(), null, cause);
        }
    }

    private static void validateShape(JsonElement value, Type type) {
        if (value == null || value.isJsonNull()) return; // DTO constructors enforce required reference fields.
        if (type instanceof ParameterizedType parameterized && parameterized.getRawType() == java.util.List.class) {
            if (!value.isJsonArray()) throw new JsonParseException("Expected response list");
            for (JsonElement item : value.getAsJsonArray()) validateShape(item, parameterized.getActualTypeArguments()[0]);
        } else if (type instanceof Class<?> recordType) {
            if (recordType.isArray()) {
                if (!value.isJsonArray()) throw new JsonParseException("Expected response array");
                for (JsonElement item : value.getAsJsonArray()) validateShape(item, recordType.componentType());
            } else if (recordType.isRecord()) {
                if (!value.isJsonObject()) throw new JsonParseException("Expected response object");
                for (var field : recordType.getRecordComponents()) {
                    JsonElement fieldValue = value.getAsJsonObject().get(field.getName());
                    if (field.getType().isPrimitive() && (fieldValue == null || fieldValue.isJsonNull()))
                        throw new JsonParseException("Missing required response field: " + field.getName());
                    validateShape(fieldValue, field.getGenericType());
                }
            }
        }
    }

    ApiException decodeApiError(HttpResponse<String> response) {
        try {
            ErrorBody error = json.fromJson(response.body(), ErrorBody.class);
            if (isValid(error)) {
                String correlationId = error.correlationId() == null
                        ? correlationId(response) : error.correlationId();
                return new ApiException(response.statusCode(), error.code(), error.message(),
                        error.fieldErrors(), correlationId);
            }
        } catch (JsonParseException cause) {
            return fallback(response, cause);
        }
        return fallback(response, null);
    }

    private static boolean isValid(ErrorBody error) {
        return error != null && error.code() != null && error.message() != null
                && (error.fieldErrors() == null || error.fieldErrors().entrySet().stream()
                .allMatch(field -> field.getKey() != null && field.getValue() != null));
    }

    private static ApiException fallback(HttpResponse<String> response, Throwable cause) {
        // Never display a raw server or proxy response body.
        return new ApiException(response.statusCode(), "HTTP_ERROR",
                "Backend request failed (HTTP " + response.statusCode() + ").",
                Map.of(), correlationId(response), cause);
    }

    private static String correlationId(HttpResponse<String> response) {
        return response.headers().firstValue("X-Correlation-ID").orElse(null);
    }

    private record ErrorBody(String code, String message, Map<String, String> fieldErrors, String correlationId) {}
}
