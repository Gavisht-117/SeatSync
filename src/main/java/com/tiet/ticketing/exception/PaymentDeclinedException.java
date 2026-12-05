package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when the payment gateway rejects a charge. Seat holds are kept so the customer can retry.
 */
public class PaymentDeclinedException extends TicketingException {

    public PaymentDeclinedException(String reason) {
        super(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_DECLINED", "Payment declined: " + reason);
    }
}
