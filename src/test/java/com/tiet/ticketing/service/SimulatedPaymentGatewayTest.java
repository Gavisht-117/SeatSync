package com.tiet.ticketing.service;

import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.exception.PaymentDeclinedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatedPaymentGatewayTest {

    private SimulatedPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        TicketingProperties props = new TicketingProperties();
        props.setPaymentLatency(Duration.ZERO);
        gateway = new SimulatedPaymentGateway(props);
    }

    @Test
    @DisplayName("a valid test card is captured and returns a transaction reference")
    void validCardIsCaptured() {
        String ref = gateway.charge("4539578763621486", "123", new BigDecimal("3500"));
        assertThat(ref).startsWith("TXN-");
    }

    @Test
    @DisplayName("Luhn-valid cards ending 0000 and 1111 are declined with distinct reasons")
    void testCardsAreDeclined() {
        assertThatThrownBy(() -> gateway.charge("4539111111110000", "123", BigDecimal.TEN))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("insufficient funds");
        assertThatThrownBy(() -> gateway.charge("4539111111151111", "123", BigDecimal.TEN))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("card expired");
    }

    @Test
    @DisplayName("a Luhn-invalid number is rejected before anything else")
    void luhnInvalidIsRejected() {
        assertThatThrownBy(() -> gateway.charge("1234567812345678", "123", BigDecimal.TEN))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("Luhn");
    }

    @Test
    @DisplayName("only the last four digits are exposed")
    void lastFourOnly() {
        assertThat(SimulatedPaymentGateway.last4("4539578763621486")).isEqualTo("1486");
    }
}
