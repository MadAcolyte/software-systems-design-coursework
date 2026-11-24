package com.dev.backend.persuasion;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Policy knobs for the AI persuasion loop, kept apart from the Gemini transport settings. */
@Component
@ConfigurationProperties(prefix = "persuasion")
@Getter
@Setter
public class PersuasionProperties {
    /** How many times the AI persona may answer one participant before the loop stops. */
    private int maxReplies = 3;
    /** How many replies may be generated for one message while validation keeps rejecting them. */
    private int maxGenerationAttempts = 3;
    /** How often the worker polls mailboxes for new replies. */
    private long pollIntervalMs = 30000;
}
