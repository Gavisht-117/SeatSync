package com.tiet.ticketing.service;

import com.tiet.ticketing.barcode.Code39;
import com.tiet.ticketing.domain.Booking;
import com.tiet.ticketing.domain.Payment;
import com.tiet.ticketing.dto.BookingView;
import com.tiet.ticketing.exception.ResourceNotFoundException;
import com.tiet.ticketing.repository.BookingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

/**
 * Read-side service for bookings (confirmation page and back office).
 */
@Service
public class BookingService {

    private final BookingRepository bookingRepository;

    public BookingService(BookingRepository bookingRepository) {
        this.bookingRepository = bookingRepository;
    }

    @Transactional(readOnly = true)
    public BookingView findByRef(String bookingRef) {
        Booking booking = bookingRepository.findDetailedByRef(bookingRef.trim().toUpperCase())
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingRef));
        return toView(booking);
    }

    @Transactional(readOnly = true)
    public List<BookingView> recentBookings() {
        return bookingRepository.findTop10ByOrderByCreatedAtDesc().stream()
                .map(this::toView)
                .toList();
    }

    private BookingView toView(Booking booking) {
        List<BookingView.TicketView> tickets = booking.getTickets().stream()
                .sorted(Comparator.comparing((com.tiet.ticketing.domain.Ticket t) -> t.getSeat().getRowLabel())
                        .thenComparingInt(t -> t.getSeat().getSeatNumber()))
                .map(t -> new BookingView.TicketView(t.getSeat().getLabel(), t.getSeat().getRowLabel(),
                        t.getSeat().getSeatNumber(), t.getSeat().getCategory().getLabel(), t.getPrice(),
                        t.getTicketCode(), Code39.encode(t.getTicketCode())))
                .toList();
        Payment payment = booking.getPayment();
        return new BookingView(booking.getBookingRef(), booking.getEvent().getName(),
                booking.getEvent().getVenue(), booking.getEvent().getCity(),
                booking.getEvent().getStartsAt(), booking.getCustomerName(),
                maskEmail(booking.getCustomerEmail()), tickets, booking.getTotalAmount(),
                booking.getStatus().name(), booking.getCreatedAt(),
                payment == null ? "-" : payment.getTransactionRef(),
                payment == null ? "----" : payment.getCardLast4());
    }

    /** {@code gavisht@example.com} becomes {@code g•••••t@example.com}. */
    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) {
            return "•••";
        }
        String local = email.substring(0, at);
        String shown = local.length() <= 2
                ? local.charAt(0) + "•"
                : local.charAt(0) + "•".repeat(local.length() - 2) + local.charAt(local.length() - 1);
        return shown + email.substring(at);
    }
}
