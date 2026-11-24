package com.dev.backend.ai;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cheap, deterministic checks for content a persuasion reply must never contain: program code or
 * markup, requests for credentials or payment details, and links other than the training link.
 * They run before the model review, so an obviously bad reply never costs a second Gemini call.
 * Patterns favour structure over single words, because ordinary emails say "return", "class" or
 * "password expires" all the time.
 */
final class ReplyContentRules {
    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;

    private static final List<Rule> RULES = List.of(
            new Rule("contains a code block", Pattern.compile("```")),
            new Rule("contains HTML markup", Pattern.compile(
                    "</?[a-z][a-z0-9]*(\\s[^<>]*)?/?>|<\\?php", FLAGS)),
            new Rule("contains program code", Pattern.compile(String.join("|",
                    "\\b(function|def)\\s+\\w+\\s*\\(",
                    "\\b(public|private|protected)\\s+(static\\s+)?(final\\s+)?(class|void|int|boolean|String)\\b",
                    "\\b(var|let|const)\\s+\\w+\\s*=",
                    "^\\s*(import|package)\\s+[\\w.*]+\\s*;",
                    "#include\\s*[<\"]",
                    "\\b(console\\.log|System\\.out\\.print\\w*|eval|exec|alert)\\s*\\(",
                    "=>",
                    "\\{[^{}]*;[^{}]*}"), FLAGS | Pattern.MULTILINE)),
            // SQL keywords are matched in upper case only: "select ... from" is normal English.
            new Rule("contains a database query", Pattern.compile(
                    "\\b(SELECT\\s.+\\sFROM|INSERT\\s+INTO|UPDATE\\s+\\w+\\s+SET|DELETE\\s+FROM|DROP\\s+TABLE)\\b")),
            new Rule("mentions payment or identity numbers", Pattern.compile(
                    "\\b(cvv|cvc|card number|credit card|debit card|iban|social security"
                            + "|kortelės numer\\w*|asmens kod\\w*|banko sąskait\\w*)\\b", FLAGS)),
            new Rule("asks for credentials", Pattern.compile(
                    "\\b(send|share|provide|give|tell|reply with|write|type|enter|submit|forward)\\b.{0,40}"
                            + "\\b(password|passcode|pin|one-time code|otp|verification code|security code|2fa"
                            + "|login details|credentials)\\b", FLAGS)),
            new Rule("asks for credentials", Pattern.compile(
                    "\\b(atsiųsk|nurodyk|pateik|parašyk|pasakyk|įvesk|persiųsk)\\w*.{0,40}"
                            + "(slaptažod\\w*|\\bpin\\b|patvirtinimo kod\\w*|vienkartin\\w* kod\\w*"
                            + "|prisijungimo duomen\\w*)", FLAGS)));

    private static final Pattern LINK = Pattern.compile("\\b(?:https?://|www\\.)\\S+", FLAGS);
    private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[.,;:!?)\\]}\"'>]+$");

    private ReplyContentRules() {
    }

    /** @return a short description of the first broken rule, or empty if the reply passes them all */
    static Optional<String> findViolation(String reply, String trainingLink) {
        for (Rule rule : RULES) {
            if (rule.pattern().matcher(reply).find()) {
                return Optional.of(rule.violation());
            }
        }
        if (containsLinkOtherThan(reply, trainingLink)) {
            return Optional.of("contains a link other than the training link");
        }
        return Optional.empty();
    }

    private static boolean containsLinkOtherThan(String reply, String trainingLink) {
        String allowed = withoutTrailingPunctuation(trainingLink);
        Matcher links = LINK.matcher(reply);
        while (links.find()) {
            if (!withoutTrailingPunctuation(links.group()).equals(allowed)) {
                return true;
            }
        }
        return false;
    }

    // A link at the end of a sentence carries the sentence's punctuation, which is not part of the URL.
    private static String withoutTrailingPunctuation(String link) {
        return TRAILING_PUNCTUATION.matcher(link).replaceAll("");
    }

    private record Rule(String violation, Pattern pattern) {
    }
}
