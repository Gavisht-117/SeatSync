package com.tiet.ticketing.lock;

import java.util.List;

/**
 * Result of an all-or-nothing hold attempt.
 *
 * @param held      every hold the caller now owns for the event, including ones it already had
 *                  (empty when {@code conflicts} is non-empty)
 * @param claimed   only the holds taken by this call, so a caller can undo exactly what it did
 * @param conflicts seat ids that were already held by another customer
 */
public record HoldOutcome(List<SeatHold> held, List<SeatHold> claimed, List<Long> conflicts) {

    public boolean isSuccess() {
        return conflicts.isEmpty();
    }
}
