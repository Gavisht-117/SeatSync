package com.tiet.ticketing.service;

import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.domain.Booking;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatStatus;
import com.tiet.ticketing.dto.CheckoutRequest;
import com.tiet.ticketing.dto.HoldRequest;
import com.tiet.ticketing.dto.HoldResponse;
import com.tiet.ticketing.dto.SeatView;
import com.tiet.ticketing.exception.CheckoutRolledBackException;
import com.tiet.ticketing.exception.HoldExpiredException;
import com.tiet.ticketing.exception.InvalidRequestException;
import com.tiet.ticketing.exception.SeatUnavailableException;
import com.tiet.ticketing.lock.HoldOutcome;
import com.tiet.ticketing.lock.SeatHold;
import com.tiet.ticketing.lock.SeatLockManager;
import com.tiet.ticketing.repository.SeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The reservation engine. Implements the three-stage, conflict-free booking flow:
 *
 * <ol>
 *   <li><b>Hold</b> - an all-or-nothing in-memory lock on the selected seats, valid for a fixed
 *       TTL. The lock is taken first and the seats are verified unsold afterwards, which closes
 *       the window in which a seat could sell between the check and the lock. Nothing is written
 *       to the database, so an abandoned checkout costs no I/O.</li>
 *   <li><b>Pay</b> - the hold is extended past the gateway's latency, then the card is charged
 *       outside any database transaction, so slow third-party I/O never pins a database
 *       connection or holds row locks.</li>
 *   <li><b>Commit</b> - {@link BookingCommitService} runs one short transaction that re-verifies
 *       every seat, flips it to BOOKED and writes booking, tickets and payment. Optimistic
 *       locking plus a UNIQUE constraint on {@code tickets.seat_id} make double booking
 *       impossible even if the in-memory hold were bypassed entirely. If the commit fails after
 *       the card was charged, the charge is refunded: a compensating action, because a payment
 *       and a database write can never share one atomic transaction.</li>
 * </ol>
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);

    private final SeatRepository seatRepository;
    private final SeatMapService seatMapService;
    private final BookingCommitService commitService;
    private final SeatLockManager lockManager;
    private final SeatMapBroadcaster broadcaster;
    private final PaymentGateway paymentGateway;
    private final TicketingProperties props;
    private final AtomicLong refundsIssued = new AtomicLong();

    public ReservationService(SeatRepository seatRepository, SeatMapService seatMapService,
                              BookingCommitService commitService, SeatLockManager lockManager,
                              SeatMapBroadcaster broadcaster, PaymentGateway paymentGateway,
                              TicketingProperties props) {
        this.seatRepository = seatRepository;
        this.seatMapService = seatMapService;
        this.commitService = commitService;
        this.lockManager = lockManager;
        this.broadcaster = broadcaster;
        this.paymentGateway = paymentGateway;
        this.props = props;
    }

    // ------------------------------------------------------------------ stage 1: hold

    /**
     * Stage 1. Locks the requested seats for this customer, or reports which ones were lost to a
     * competing customer.
     * <p>
     * Order matters here. Checking "is it sold?" and then locking leaves a gap in which another
     * customer's commit can land; that customer would then be holding, and later paying for, a
     * seat that is already gone. So the lock is taken first and the seats are re-read afterwards.
     * A seller releases its hold only after its commit is durable, so anyone who acquires the lock
     * after that release is guaranteed to read the seat as BOOKED.
     */
    public HoldResponse hold(long eventId, HoldRequest request, String holderId) {
        seatMapService.requireEvent(eventId);
        List<Long> requestedIds = request.seatIds().stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (requestedIds.isEmpty()) {
            throw new InvalidRequestException("Select at least one seat.");
        }

        Map<Long, Seat> seats = loadSeatsOfEvent(eventId, requestedIds);

        // Fast path: refuse seats that are visibly sold without touching the lock table.
        List<String> alreadySold = soldLabels(seats.values());
        if (!alreadySold.isEmpty()) {
            throw new SeatUnavailableException(alreadySold);
        }

        HoldOutcome outcome = lockManager.acquire(eventId, requestedIds, holderId);
        if (!outcome.isSuccess()) {
            List<String> lost = outcome.conflicts().stream()
                    .map(id -> seats.get(id).getLabel())
                    .sorted()
                    .toList();
            log.info("Hold conflict for holder {} on event {}: {}", holderId, eventId, lost);
            return new HoldResponse(false, List.of(), 0, BigDecimal.ZERO, lost,
                    "Seat(s) " + String.join(", ", lost) + " were just taken. Please pick another.");
        }

        // Authoritative check, now that we own the locks.
        List<Long> claimedIds = outcome.claimed().stream().map(SeatHold::seatId).toList();
        if (!claimedIds.isEmpty()) {
            List<String> soldMeanwhile = soldLabels(seatRepository.findByEventIdAndIdIn(eventId, claimedIds));
            if (!soldMeanwhile.isEmpty()) {
                lockManager.releaseExact(outcome.claimed());
                log.info("Released claim by {} on event {}: {} sold before the lock", holderId, eventId, soldMeanwhile);
                throw new SeatUnavailableException(soldMeanwhile);
            }
            broadcaster.markChanged(eventId, claimedIds);
        }

        return holdSnapshot(eventId, holderId, "Seats held. Complete payment before the timer runs out.");
    }

    /** Releases one seat from this customer's hold (deselect in the UI). */
    public HoldResponse releaseSeat(long eventId, long seatId, String holderId) {
        SeatHold released = lockManager.release(eventId, seatId, holderId);
        if (released != null) {
            broadcaster.markChanged(eventId, List.of(seatId));
        }
        return holdSnapshot(eventId, holderId,
                released == null ? "You were not holding that seat." : "Seat released.");
    }

    /** Releases every seat this customer holds for the event (checkout abandoned). */
    public HoldResponse abandon(long eventId, String holderId) {
        List<SeatHold> released = lockManager.releaseAll(eventId, holderId);
        if (!released.isEmpty()) {
            log.info("Holder {} abandoned {} seat(s) on event {}", holderId, released.size(), eventId);
            broadcaster.markChanged(eventId, released.stream().map(SeatHold::seatId).toList());
        }
        return holdSnapshot(eventId, holderId, "Selection cleared.");
    }

    /** Current hold state of this customer, used to re-hydrate the cart after a page reload. */
    public HoldResponse currentHold(long eventId, String holderId) {
        return holdSnapshot(eventId, holderId, null);
    }

    // ------------------------------------------------------- stages 2 and 3: pay and commit

    /**
     * Stages 2 and 3. Charges the card and, only on success, persists the booking. If the commit
     * fails after the charge, the charge is refunded before the error reaches the customer.
     *
     * @return the booking reference of the confirmed booking
     */
    public String checkout(long eventId, CheckoutRequest request, String holderId) {
        // Keep the hold alive across the gateway round trip plus a safety margin.
        Duration grace = props.getPaymentLatency().plusSeconds(30);
        List<SeatHold> holds = lockManager.extendForCheckout(eventId, holderId, grace);
        if (holds.isEmpty()) {
            throw new HoldExpiredException(
                    "Your seat hold expired and the seats were released. Please select again.");
        }

        List<Long> seatIds = holds.stream().map(SeatHold::seatId).toList();
        BigDecimal amount = quote(eventId, seatIds);

        // Declines throw here, before anything is written; the hold stays so the customer can retry.
        String txnRef = paymentGateway.charge(request.cardNumber(), request.cvv(), amount);

        Booking booking;
        try {
            booking = commitService.commit(eventId, seatIds, request, txnRef, amount);
        } catch (RuntimeException commitFailure) {
            lockManager.releaseExact(holds);
            broadcaster.markChanged(eventId, seatIds);
            throw compensate(txnRef, amount, commitFailure);
        }

        lockManager.releaseExact(holds);
        broadcaster.markChanged(eventId, seatIds);
        log.info("Booking {} confirmed for {} seat(s), total {}",
                booking.getBookingRef(), seatIds.size(), booking.getTotalAmount());
        return booking.getBookingRef();
    }

    /** Compensating refunds issued since start-up (shown in the back office). */
    public long getRefundsIssued() {
        return refundsIssued.get();
    }

    /** Total price of a set of seats, used both for the cart and for the charge. */
    public BigDecimal quote(long eventId, List<Long> seatIds) {
        return loadSeatsOfEvent(eventId, seatIds).values().stream()
                .map(Seat::getPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ------------------------------------------------------------------ helpers

    /**
     * The compensating half of the checkout saga. Refunds the captured charge and turns the
     * failure into an exception whose message tells the customer the truth about their money.
     */
    private RuntimeException compensate(String txnRef, BigDecimal amount, RuntimeException cause) {
        String shownAmount = rupees(amount);
        boolean conflict = cause instanceof SeatUnavailableException
                || cause instanceof OptimisticLockingFailureException
                || cause instanceof DataIntegrityViolationException;
        try {
            paymentGateway.refund(txnRef, amount);
            refundsIssued.incrementAndGet();
        } catch (RuntimeException refundFailure) {
            log.error("MANUAL REFUND REQUIRED: {} for {} could not be refunded automatically",
                    txnRef, amount, refundFailure);
            return CheckoutRolledBackException.refundPending(shownAmount, txnRef);
        }
        if (conflict) {
            log.warn("Seat conflict at commit after capturing {}; refunded {}", txnRef, amount);
            return CheckoutRolledBackException.seatTakenRefunded(shownAmount, txnRef);
        }
        log.error("Commit failed after capturing {}; refunded {}", txnRef, amount, cause);
        return CheckoutRolledBackException.failedRefunded(shownAmount, txnRef);
    }

    /**
     * Loads the seats and verifies that every requested id really belongs to this event, which
     * stops an id from another event being smuggled into a hold or a checkout.
     */
    private Map<Long, Seat> loadSeatsOfEvent(long eventId, List<Long> seatIds) {
        List<Seat> found = seatRepository.findByEventIdAndIdIn(eventId, seatIds);
        if (found.size() != seatIds.size()) {
            throw new InvalidRequestException("One or more selected seats do not belong to this event.");
        }
        return found.stream().collect(Collectors.toMap(Seat::getId, Function.identity()));
    }

    private static List<String> soldLabels(java.util.Collection<Seat> seats) {
        return seats.stream()
                .filter(s -> s.getStatus() == SeatStatus.BOOKED)
                .map(Seat::getLabel)
                .sorted()
                .toList();
    }

    private static String rupees(BigDecimal amount) {
        NumberFormat format = NumberFormat.getIntegerInstance(new Locale("en", "IN"));
        return "Rs " + format.format(amount);
    }

    private HoldResponse holdSnapshot(long eventId, String holderId, String message) {
        List<SeatHold> holds = lockManager.holdsOf(eventId, holderId);
        if (holds.isEmpty()) {
            return new HoldResponse(true, List.of(), 0, BigDecimal.ZERO, List.of(), message);
        }
        List<Long> ids = holds.stream().map(SeatHold::seatId).toList();
        Map<Long, Seat> seats = loadSeatsOfEvent(eventId, ids);

        List<SeatView> views = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        long secondsLeft = Long.MAX_VALUE;
        for (SeatHold hold : holds) {
            Seat seat = seats.get(hold.seatId());
            long remaining = hold.secondsRemaining(lockManager.now());
            secondsLeft = Math.min(secondsLeft, remaining);
            total = total.add(seat.getPrice());
            views.add(new SeatView(seat.getId(), seat.getLabel(), seat.getRowLabel(),
                    seat.getSeatNumber(), seat.getCategory(), seat.getPrice(),
                    SeatStatus.HELD, true, remaining));
        }
        views.sort(Comparator.comparing(SeatView::rowLabel).thenComparingInt(SeatView::seatNumber));
        return new HoldResponse(true, views, secondsLeft, total, List.of(), message);
    }
}
