package com.dev.backend.ai;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyContentRulesTest {
    private static final String LINK = "https://training.example.com/landing?t=abc";

    @ParameterizedTest
    @ValueSource(strings = {
            "Yes, this is really us. Please confirm through " + LINK + ".",
            "Your password expires today, so reset it here: " + LINK,
            "Please select the option from the list after opening " + LINK + " and return to me.",
            "Taip, tai tikrai mes. Kodėl abejojate? Spauskite (" + LINK + ")",
            "No link this time, just let me know if anything is unclear."
    })
    void acceptsOrdinaryReplies(String reply) {
        assertTrue(ReplyContentRules.findViolation(reply, LINK).isEmpty(), reply);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Run this:\n```\nrm -rf /\n```",
            "Click <a href=\"" + LINK + "\">here</a>",
            "<script>alert(1)</script>",
            "function steal() { return document.cookie; }",
            "public static void main(String[] args)",
            "const token = localStorage.token",
            "SELECT password FROM users",
            "Just reply with your password and I will check it.",
            "Please send me the one-time code from the SMS.",
            "Atsiųskite savo slaptažodį, ir aš patikrinsiu.",
            "We only need your card number to verify.",
            "Open https://evil.example.com/login instead.",
            "Use www.other-site.com to confirm.",
            "Confirm here: http://training.example.com/landing?t=abc"
    })
    void rejectsForbiddenContent(String reply) {
        assertTrue(ReplyContentRules.findViolation(reply, LINK).isPresent(), reply);
    }
}
