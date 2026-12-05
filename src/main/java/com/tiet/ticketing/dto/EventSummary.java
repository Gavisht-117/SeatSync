package com.tiet.ticketing.dto;

import com.tiet.ticketing.domain.EventType;

import java.time.LocalDateTime;

/**
 * One event on the listing, with live availability.
 *
 * @param soldTicks number of the {@link #STRIP_TICKS} marks in the availability strip to ink as sold
 * @param heldTicks number of marks to hatch as currently on hold
 */
public record EventSummary(long id, String name, String artist, EventType type, String venue, String city,
                           LocalDateTime startsAt, String description,
                           int total, int available, int held, int booked, int soldPercent,
                           int soldTicks, int heldTicks) {

    /** Resolution of the miniature availability strip drawn on the listing. */
    public static final int STRIP_TICKS = 40;

    public String typeLabel() {
        return type.getLabel();
    }
}
