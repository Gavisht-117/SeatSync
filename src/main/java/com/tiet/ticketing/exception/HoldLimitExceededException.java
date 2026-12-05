package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

/**
 * Thrown when a customer tries to hold more seats than the per-customer limit (anti-scalping).
 */
public class HoldLimitExceededException extends TicketingException {

    public HoldLimitExceededException(int limit) {
        super(HttpStatus.UNPROCESSABLE_ENTITY, "HOLD_LIMIT_EXCEEDED",
                "You can hold at most " + limit + " seats per event.");
    }
}
