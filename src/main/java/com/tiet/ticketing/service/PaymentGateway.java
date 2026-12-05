package com.tiet.ticketing.service;

import com.tiet.ticketing.exception.PaymentDeclinedException;

import java.math.BigDecimal;

/**
 * Abstraction over the card processor, so the reservation flow can be tested without real I/O.
 */
public interface PaymentGateway {

    /**
     * Charges the card and returns the gateway transaction reference.
     *
     * @throws PaymentDeclinedException if the charge is refused
     */
    String charge(String cardNumber, String cvv, BigDecimal amount);

    /**
     * Returns a captured charge in full. This is the compensating action for a checkout whose
     * payment succeeded but whose booking could not be committed.
     *
     * @throws RuntimeException if the gateway cannot process the refund; the caller must then
     *                          flag the transaction for manual follow-up rather than claim success
     */
    void refund(String transactionRef, BigDecimal amount);
}
