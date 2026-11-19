package com.dev.backend.email;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class EmailAddressesTest {
    @Test
    void acceptsOneAddressWithOptionalDisplayName() throws Exception {
        assertTrue(EmailAddresses.isValidSingle("sender@example.com"));
        assertEquals("sender@example.com",
                EmailAddresses.parseSingle("Security Team <sender@example.com>").getAddress());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "not-an-address", "a@example.com, b@example.com",
            "team: a@example.com;", "a@example.com\r\nBcc: b@example.com", "a@example.com\n"})
    void rejectsAnythingButOneSingleLineAddress(String value) {
        assertFalse(EmailAddresses.isValidSingle(value));
    }
}
