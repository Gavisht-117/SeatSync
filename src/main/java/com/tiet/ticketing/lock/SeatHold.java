package com.tiet.ticketing.lock;

import java.time.Duration;
import java.time.Instant;

/**
 * Immutable record of a temporary, in-memory lock on one seat.
 *
 * @param seatId     the locked seat
 * @param eventId    the event the seat belongs to
 * @param holderId   opaque id of the customer (browser session) holding the lock
 * @param acquiredAt when the lock was taken
 * @param expiresAt  when the lock is automatically released
 */
public record SeatHold(long seatId, long eventId, String holderId, Instant acquiredAt, Instant expiresAt) {

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public boolean isOwnedBy(String holder) {
        return holderId.equals(holder);
    }

    public long secondsRemaining(Instant now) {
        return Math.max(0, Duration.between(now, expiresAt).toSeconds());
    }

    SeatHold withExpiry(Instant newExpiry) {
        return new SeatHold(seatId, eventId, holderId, acquiredAt, newExpiry);
    }
}
