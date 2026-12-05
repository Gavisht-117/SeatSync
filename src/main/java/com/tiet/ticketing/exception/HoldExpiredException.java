package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when checkout is attempted without a live seat hold (expired or never taken).
 */
public class HoldExpiredException extends TicketingException {

    public HoldExpiredException(String message) {
        super(HttpStatus.GONE, "HOLD_EXPIRED", message);
    }
}
