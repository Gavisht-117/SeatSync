package com.tiet.ticketing.dto;

import com.tiet.ticketing.domain.SeatCategory;
import com.tiet.ticketing.domain.SeatStatus;

import java.math.BigDecimal;

/**
 * One seat as rendered on the live seat map.
 *
 * @param mine true when the current browser session owns the hold on this seat
 */
public record SeatView(long id, String label, String rowLabel, int seatNumber,
                       SeatCategory category, BigDecimal price, SeatStatus status,
                       boolean mine, long holdSecondsLeft) {
}
