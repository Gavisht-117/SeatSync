package com.tiet.ticketing.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Full live seat map for one event: seats grouped by row plus aggregate counters.
 *
 * @param version monotonic counter bumped on every seat state change, used by clients to skip
 *                redundant re-renders
 */
public record SeatMapView(long eventId, String eventName, long version,
                          Map<String, List<SeatView>> rows,
                          int available, int held, int booked, int total,
                          List<SeatView> myHolds, long myHoldSecondsLeft,
                          BigDecimal myHoldTotal) {
}
