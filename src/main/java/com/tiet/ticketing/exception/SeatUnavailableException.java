package com.tiet.ticketing.exception;

import org.springframework.http.HttpStatus;

import java.util.List;

/**
 * Thrown when a requested seat is already held by someone else or already sold.
 */
public class SeatUnavailableException extends TicketingException {

    private final List<String> seatLabels;

    public SeatUnavailableException(List<String> seatLabels) {
        super(HttpStatus.CONFLICT, "SEAT_UNAVAILABLE",
                "Seat(s) " + String.join(", ", seatLabels) + " were just taken by another customer.");
        this.seatLabels = List.copyOf(seatLabels);
    }

    public List<String> getSeatLabels() { return seatLabels; }
}
