package com.dev.desktop.engineer;

/** Whether the organization currently has a Gmail connection for each purpose. */
public record GmailStatus(boolean sender, boolean reports) {
}
