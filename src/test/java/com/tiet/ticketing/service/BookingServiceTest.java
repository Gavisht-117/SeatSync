package com.tiet.ticketing.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BookingServiceTest {

    @ParameterizedTest
    @CsvSource({
            "gavisht@example.com, g•••••t@example.com",
            "ab@example.com,      a•@example.com",
            "x@example.com,       x•@example.com",
            "not-an-email,        •••"
    })
    @DisplayName("the public confirmation page never shows a full email address")
    void emailIsMasked(String email, String expected) {
        assertThat(BookingService.maskEmail(email)).isEqualTo(expected);
    }
}
