package com.dev.backend.ai;

/** The outcome of validating one generated reply. A rejection always carries a reason. */
public record ReplyVerdict(boolean approved, String reason) {

    public ReplyVerdict {
        if (!approved && (reason == null || reason.isBlank())) {
            throw new IllegalArgumentException("A rejection needs a reason");
        }
    }

    public static ReplyVerdict approve() {
        return new ReplyVerdict(true, null);
    }

    public static ReplyVerdict reject(String reason) {
        return new ReplyVerdict(false, reason);
    }
}
