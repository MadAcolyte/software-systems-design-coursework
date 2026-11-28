package com.dev.desktop.configuration;

/** Whether the organization currently has a Gmail connection for each purpose. */
public record GmailStatus(boolean sender, boolean reports) {
}
