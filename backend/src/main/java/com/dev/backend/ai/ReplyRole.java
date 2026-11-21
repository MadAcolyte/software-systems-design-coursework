package com.dev.backend.ai;

/** Who wrote one message in a persuasion thread. Stored by name, so renaming requires a data migration. */
public enum ReplyRole {
    FROM_TARGET,
    FROM_AI
}
