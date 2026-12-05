package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

public class InvalidRequestException extends TicketingException {

    public InvalidRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }
}
