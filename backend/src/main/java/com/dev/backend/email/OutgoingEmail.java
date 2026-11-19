package com.dev.backend.email;

/** One HTML email exactly as it will be sent; the sender validates it before any provider call. */
public record OutgoingEmail(String sender, String recipient, String subject, String bodyHtml) {
}
