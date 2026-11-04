package phishing_simulation.com.phishing_simulation_system.ai;

import phishing_simulation.com.phishing_simulation_system.domain.communication.Conversation;
import phishing_simulation.com.phishing_simulation_system.domain.communication.ConversationType;

import java.util.Objects;

/** Scenario information available to the simulated sender, without user secrets. */
public record SenderContext(String campaignName, String subjectLine, String initialMessage) {
    public SenderContext {
        campaignName = requireText(campaignName, "Campaign name");
        subjectLine = requireText(subjectLine, "Subject line");
        initialMessage = requireText(initialMessage, "Initial message");
    }

    public static SenderContext from(Conversation conversation) {
        Objects.requireNonNull(conversation, "Conversation is required");
        if (conversation.getType() != ConversationType.SIMULATION) {
            throw new IllegalArgumentException("Only simulations have a simulated sender");
        }
        var campaign = conversation.getSimulation().getCampaign();
        var template = campaign.getTemplate();
        return new SenderContext(campaign.getName(), template.getSubjectLine(), template.getBodyHtml());
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return value;
    }
}
