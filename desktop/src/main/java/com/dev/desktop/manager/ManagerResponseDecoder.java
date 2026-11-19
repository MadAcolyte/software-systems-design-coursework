package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.manager.ManagerApiClient.*;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

final class ManagerResponseDecoder {
    private static final String JSON_TEMPLATE = "template";
    private static final String JSON_ANALYST = "analyst";
    private static final String JSON_TARGETS = "targets";
    private static final String JSON_STATUS = "status";
    private static final String JSON_CREATED_AT = "createdAt";
    private static final String JSON_COMPLETED_AT = "completedAt";
    private static final String INVALID_MANAGER_RESPONSE = "The server returned invalid manager data.";

    private final ObjectMapper mapper = new ObjectMapper();

    JsonNode readJson(String body) throws ApiException {
        try {
            JsonNode node = mapper.readTree(body);
            if (node == null || node.isNull()) {
                throw invalidResponse();
            }
            return node;
        } catch (JsonProcessingException exception) {
            throw invalidResponse();
        }
    }

    Campaign readCampaign(JsonNode node) throws ApiException {
        try {
            TemplateOption template = readTemplate(node.path(JSON_TEMPLATE));
            Person analyst = readPerson(node.path(JSON_ANALYST));
            List<Person> targets = new ArrayList<>();
            for (JsonNode target : requireArray(node.path(JSON_TARGETS))) {
                targets.add(readPerson(target));
            }
            return new Campaign(requiredId(node), requiredText(node, Constants.JSON_NAME), Status.valueOf(requiredText(node, JSON_STATUS)),
                    template, analyst, targets,
                    optionalInstant(node, JSON_CREATED_AT), optionalInstant(node, JSON_COMPLETED_AT));
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw invalidResponse();
        }
    }

    TemplateOption readTemplate(JsonNode node) throws ApiException {
        return new TemplateOption(requiredId(node), requiredText(node, Constants.JSON_NAME));
    }

    Person readPerson(JsonNode node) throws ApiException {
        return new Person(requiredId(node), node.path(Constants.JSON_NAME).asText(""), node.path(Constants.JSON_SURNAME).asText(""),
                requiredText(node, Constants.JSON_EMAIL), readRole(node));
    }

    private UserRole readRole(JsonNode node) throws ApiException {
        try {
            return UserRole.valueOf(requiredText(node, Constants.JSON_ROLE));
        } catch (IllegalArgumentException exception) {
            throw invalidResponse();
        }
    }

    private Instant optionalInstant(JsonNode node, String key) {
        JsonNode value = node.path(key);
        return value.isNull() || value.isMissingNode() ? null : Instant.parse(value.asText());
    }

    JsonNode requireArray(JsonNode node) throws ApiException {
        if (!node.isArray()) {
            throw invalidResponse();
        }
        return node;
    }

    private long requiredId(JsonNode node) throws ApiException {
        JsonNode value = node.path(Constants.JSON_ID);
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw invalidResponse();
        }
        return value.longValue();
    }

    private String requiredText(JsonNode node, String key) throws ApiException {
        JsonNode value = node.path(key);
        if (!value.isTextual() || value.textValue().isBlank()) {
            throw invalidResponse();
        }
        return value.textValue();
    }

    private ApiException invalidResponse() {
        return new ApiException(INVALID_MANAGER_RESPONSE);
    }
}
