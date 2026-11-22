package com.dev.backend.gmail;

/**
 * What a connected Gmail mailbox is used for. One organization may connect one of each:
 * SENDER delivers campaign emails and holds their reply threads; REPORTS receives forwarded
 * phishing reports. Stored by name, so renaming a value requires a data migration.
 */
public enum GmailConnectionPurpose {
    SENDER,
    REPORTS
}
