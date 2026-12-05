package com.tiet.ticketing.service;

import com.tiet.ticketing.domain.Booking;
import com.tiet.ticketing.domain.Event;
import com.tiet.ticketing.domain.Payment;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatStatus;
import com.tiet.ticketing.domain.Ticket;
import com.tiet.ticketing.dto.CheckoutRequest;
import com.tiet.ticketing.exception.InvalidRequestException;
import com.tiet.ticketing.exception.ResourceNotFoundException;
import com.tiet.ticketing.exception.SeatUnavailableException;
import com.tiet.ticketing.repository.BookingRepository;
import com.tiet.ticketing.repository.EventRepository;
import com.tiet.ticketing.repository.SeatRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Comparator;
import java.util.List;

/**
 * Stage 3 of the booking flow, in its own bean so that Spring's transaction proxy actually
 * applies (a {@code @Transactional} method called from inside the same class is invoked directly
 * on {@code this} and would run with no transaction at all).
 * <p>
 * The transaction is deliberately short: no network I/O happens inside it, only the seat
 * re-verification and the three inserts.
 */
@Service
public class BookingCommitService {

    private static final char[] REF_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final SeatRepository seatRepository;
    private final BookingRepository bookingRepository;
    private final EventRepository eventRepository;
    private final SecureRandom random = new SecureRandom();

    public BookingCommitService(SeatRepository seatRepository, BookingRepository bookingRepository,
                                EventRepository eventRepository) {
        this.seatRepository = seatRepository;
        this.bookingRepository = bookingRepository;
        this.eventRepository = eventRepository;
    }

    /**
     * Re-verifies every held seat and writes booking, tickets and payment atomically.
     *
     * @throws SeatUnavailableException if any seat was sold between the hold and the commit
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Booking commit(long eventId, List<Long> seatIds, CheckoutRequest request,
                          String txnRef, BigDecimal expectedAmount) {
        List<Seat> seats = seatRepository.findByEventIdAndIdIn(eventId, seatIds);
        if (seats.size() != seatIds.size()) {
            throw new InvalidRequestException("One or more seats no longer belong to this event.");
        }

        List<String> conflicts = seats.stream()
                .filter(s -> s.getStatus() != SeatStatus.AVAILABLE)
                .map(Seat::getLabel)
                .sorted()
                .toList();
        if (!conflicts.isEmpty()) {
            throw new SeatUnavailableException(conflicts);
        }

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event", eventId));

        Booking booking = new Booking(nextBookingRef(), event,
                request.customerName().trim(), request.customerEmail().trim().toLowerCase());

        seats.stream()
                .sorted(Comparator.comparing(Seat::getRowLabel).thenComparingInt(Seat::getSeatNumber))
                .forEach(seat -> {
                    seat.markBooked();
                    booking.addTicket(new Ticket(booking, seat, nextTicketCode()));
                });

        if (expectedAmount.compareTo(booking.getTotalAmount()) != 0) {
            // Prices changed between the quote and the commit: refuse rather than mis-charge.
            throw new InvalidRequestException("The total changed while you were paying. "
                    + "Nothing was booked; please try again.");
        }

        booking.attachPayment(new Payment(booking, booking.getTotalAmount(), txnRef,
                SimulatedPaymentGateway.last4(request.cardNumber())));

        return bookingRepository.save(booking);
    }

    private String nextBookingRef() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder("SS");
            for (int i = 0; i < 6; i++) {
                sb.append(REF_ALPHABET[random.nextInt(REF_ALPHABET.length)]);
            }
            String ref = sb.toString();
            if (!bookingRepository.existsByBookingRef(ref)) {
                return ref;
            }
        }
        throw new IllegalStateException("Could not allocate a unique booking reference");
    }

    private String nextTicketCode() {
        StringBuilder sb = new StringBuilder("TKT-");
        for (int i = 0; i < 10; i++) {
            sb.append(REF_ALPHABET[random.nextInt(REF_ALPHABET.length)]);
        }
        return sb.toString();
    }
}
