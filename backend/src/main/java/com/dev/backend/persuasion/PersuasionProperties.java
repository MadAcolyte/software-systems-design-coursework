package com.dev.backend.persuasion;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Server-wide settings of the AI persuasion loop, read from the environment at startup.
 * The two limits are only defaults: an organization's saved {@link AiSettings} take precedence.
 */
@Component
@ConfigurationProperties(prefix = "persuasion")
@Getter
@Setter
public class PersuasionProperties {
    /** Default for how many times the AI persona may answer one participant before the loop stops. */
    private int maxReplies = 3;
    /** Default for how many replies may be generated for one message while validation keeps rejecting them. */
    private int maxGenerationAttempts = 3;
    /** How often the worker polls mailboxes for new replies; one schedule serves every organization. */
    private long pollIntervalMs = 30000;
}
