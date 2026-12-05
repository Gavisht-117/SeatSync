package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

public class ResourceNotFoundException extends TicketingException {

    public ResourceNotFoundException(String resource, Object id) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", resource + " '" + id + "' was not found.");
    }
}
