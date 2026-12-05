package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

public class RateLimitExceededException extends TicketingException {

    public RateLimitExceededException() {
        super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                "Too many requests. The box office is busy, please retry in a moment.");
    }
}
