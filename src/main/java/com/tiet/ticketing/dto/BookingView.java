package com.tiet.ticketing.dto;

import com.tiet.ticketing.barcode.Code39;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Read model of a confirmed booking.
 *
 * @param maskedEmail the address as shown on the public confirmation page; anyone holding the
 *                    booking reference can open that page, so it never shows the full address
 */
public record BookingView(String bookingRef, String eventName, String venue, String city,
                          LocalDateTime eventStartsAt, String customerName, String maskedEmail,
                          List<TicketView> tickets, BigDecimal total, String status,
                          LocalDateTime bookedAt, String transactionRef, String cardLast4) {

    public record TicketView(String seatLabel, String rowLabel, int seatNumber, String category,
                             BigDecimal price, String ticketCode, Code39.Barcode barcode) {
    }
}
