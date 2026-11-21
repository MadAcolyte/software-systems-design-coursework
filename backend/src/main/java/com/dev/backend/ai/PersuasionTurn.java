package com.dev.backend.ai;

import java.util.Objects;

/** One message already exchanged in the thread, as plain text the model can read. */
public record PersuasionTurn(ReplyRole role, String text) {
    public PersuasionTurn {
        Objects.requireNonNull(role, "Role is required");
        Objects.requireNonNull(text, "Text is required");
    }
}
