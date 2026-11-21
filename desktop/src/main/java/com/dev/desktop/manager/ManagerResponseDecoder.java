package com.dev.desktop.manager;

import com.dev.desktop.Constants;
import com.dev.desktop.manager.CampaignSummary.*;
import com.dev.desktop.manager.ManagerApiClient.*;
import com.dev.desktop.user.UserRole;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Campaign JSON decoding shared by the manager and analyst API clients. */
public final class ManagerResponseDecoder {
    private static final String JSON_TEMPLATE = "template";
    private static final String JSON_ANALYST = "analyst";
    private static final String JSON_TARGETS = "targets";
    private static final String JSON_STATUS = "status";
    private static final String JSON_CREATED_AT = "createdAt";
    private static final String JSON_COMPLETED_AT = "completedAt";
    private static final String JSON_TARGETED = "targeted";
    private static final String JSON_OUTCOMES = "outcomes";
    private static final String JSON_DELIVERIES = "deliveries";
    private static final String JSON_PARTICIPANTS = "participants";
    private static final String JSON_STATE = "state";
    private static final String JSON_OUTCOME = "outcome";
    private static final String JSON_SENT_AT = "sentAt";
    private static final String INVALID_MANAGER_RESPONSE = "The server returned invalid manager data.";

    private final ObjectMapper mapper = new ObjectMapper();

    public JsonNode readJson(String body) throws ApiException {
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

    public Campaign readCampaign(JsonNode node) throws ApiException {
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

    CampaignSummary readSummary(JsonNode node) throws ApiException {
        try {
            List<ParticipantResult> participants = new ArrayList<>();
            for (JsonNode participant : requireArray(node.path(JSON_PARTICIPANTS))) {
                participants.add(readParticipantResult(participant));
            }
            return new CampaignSummary(requiredCount(node, JSON_TARGETED),
                    readCounts(node.path(JSON_OUTCOMES), Outcome.class),
                    readCounts(node.path(JSON_DELIVERIES), DeliveryStatus.class), participants);
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            throw invalidResponse();
        }
    }

    private ParticipantResult readParticipantResult(JsonNode node) throws ApiException {
        return new ParticipantResult(requiredId(node), node.path(Constants.JSON_NAME).asText(""),
                node.path(Constants.JSON_SURNAME).asText(""), requiredText(node, Constants.JSON_EMAIL),
                ParticipantState.valueOf(requiredText(node, JSON_STATE)),
                Outcome.valueOf(requiredText(node, JSON_OUTCOME)), optionalInstant(node, JSON_SENT_AT));
    }

    /** The backend reports every value, zero included; a missing one means the response cannot be trusted. */
    private <E extends Enum<E>> Map<E, Integer> readCounts(JsonNode node, Class<E> type) throws ApiException {
        Map<E, Integer> counts = new EnumMap<>(type);
        for (E value : type.getEnumConstants()) {
            counts.put(value, requiredCount(node, value.name()));
        }
        return counts;
    }

    private int requiredCount(JsonNode node, String key) throws ApiException {
        JsonNode value = node.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {
            throw invalidResponse();
        }
        return value.intValue();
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

    public JsonNode requireArray(JsonNode node) throws ApiException {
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
