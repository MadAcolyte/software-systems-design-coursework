package com.dev.backend.email;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/** The single rule for what counts as one usable email address in a header. */
public final class EmailAddresses {
    private EmailAddresses() {
    }

    /** Parses exactly one strictly valid address; line breaks and address groups are rejected. */
    public static InternetAddress parseSingle(String value) throws AddressException {
        // Line breaks would let a caller inject extra headers into the message.
        if (value == null || value.isBlank() || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
            throw new AddressException("A single-line address is required");
        }
        InternetAddress address = new InternetAddress(value, true);
        address.validate();
        if (address.isGroup()) {
            throw new AddressException("Address groups are not supported");
        }
        return address;
    }

    public static boolean isValidSingle(String value) {
        try {
            parseSingle(value);
            return true;
        } catch (AddressException exception) {
            return false;
        }
    }
}
