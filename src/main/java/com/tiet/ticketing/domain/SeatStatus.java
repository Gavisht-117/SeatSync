package com.tiet.ticketing.domain;

/**
 * Seat state as seen by clients.
 * <p>
 * Only {@link #AVAILABLE} and {@link #BOOKED} are persisted. {@link #HELD} lives purely in the
 * in-memory lock table and is never written to the database, so abandoned checkouts cost nothing.
 */
public enum SeatStatus {
    AVAILABLE,
    HELD,
    BOOKED
}
