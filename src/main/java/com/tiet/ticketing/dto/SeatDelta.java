package com.tiet.ticketing.dto;

import com.tiet.ticketing.domain.SeatStatus;

import java.util.List;

/**
 * A batch of seat changes pushed to every browser watching an event.
 * <p>
 * Each entry carries the seat's <em>current</em> public status, never who holds it, so applying
 * a delta is idempotent and one customer's activity is never exposed to another.
 *
 * @param v       monotonic version, assigned when the batch is published
 * @param seats   seats whose state changed since the previous batch
 */
public record SeatDelta(long v, List<SeatState> seats, int available, int held, int booked) {

    public record SeatState(long id, SeatStatus s) {
    }

    public SeatDelta withVersion(long version) {
        return new SeatDelta(version, seats, available, held, booked);
    }
}
