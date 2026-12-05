package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

/**
 * Base class for all business exceptions. Each subclass carries an HTTP status and a stable
 * machine-readable error code so the API layer can translate it without {@code instanceof} chains.
 */
public abstract class TicketingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected TicketingException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
}
