package com.dev.backend.ai;

import com.google.api.client.json.GenericJson;
import com.google.api.client.util.Key;

import java.util.List;

/**
 * JSON body for Gemini generateContent: a fixed system instruction plus the single user turn.
 * A null role is omitted during serialization, as systemInstruction requires.
 */
class GeminiRequest extends GenericJson {
    @Key("systemInstruction")
    private Content systemInstruction;
    @Key("contents")
    private List<Content> contents;

    static GeminiRequest from(String systemInstruction, String userText) {
        GeminiRequest request = new GeminiRequest();
        request.systemInstruction = Content.of(null, systemInstruction);
        request.contents = List.of(Content.of("user", userText));
        return request;
    }

    static class Content extends GenericJson {
        @Key("role")
        String role;
        @Key("parts")
        List<Part> parts;

        static Content of(String role, String text) {
            Content content = new Content();
            content.role = role;
            content.parts = List.of(Part.of(text));
            return content;
        }
    }

    static class Part extends GenericJson {
        @Key("text")
        String text;

        static Part of(String text) {
            Part part = new Part();
            part.text = text;
            return part;
        }
    }
}
