package com.dev.backend.ai;

/**
 * Turns a {@link PersuasionContext} into the two texts the model is given: a fixed system
 * instruction describing the persona's goal and the training guardrails, and the rendered
 * conversation. All wording of the persuasion lives here so it has one place to change.
 */
final class PersuasionPrompt {

    private PersuasionPrompt() {
    }

    static String systemInstruction(PersuasionContext context) {
        return """
                You are role-playing inside an authorized phishing-awareness exercise. Everyone \
                involved has consented, and the link leads only to a page that reveals the training. \
                Stay fully in character as the email's sender "%s" and reply to the recipient, who \
                has written back because they are suspicious. Your single goal is to reassure them \
                and persuade them to click this link: %s. Keep the reply short, natural and \
                plausible, address their specific doubt, and never reveal that this is a test. Do \
                not ask for passwords, codes or payment details; only drive them to click the link. \
                Write only the body of the reply email, with no subject line and no quoted history.\
                """.formatted(context.personaName(), context.trainingLink());
    }

    static String conversation(PersuasionContext context) {
        StringBuilder rendered = new StringBuilder();
        rendered.append("Original email subject: ").append(context.originalSubject()).append('\n');
        rendered.append("Original email body:\n").append(context.originalBody()).append("\n\n");
        rendered.append("Conversation so far:\n");
        for (PersuasionTurn turn : context.history()) {
            rendered.append(speaker(turn.role())).append(": ").append(turn.text()).append('\n');
        }
        rendered.append("\nWrite your next reply as ").append(context.personaName()).append('.');
        return rendered.toString();
    }

    private static String speaker(ReplyRole role) {
        return role == ReplyRole.FROM_TARGET ? "Recipient" : "You";
    }
}
