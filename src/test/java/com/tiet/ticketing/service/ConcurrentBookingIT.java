package com.tiet.ticketing.service;

import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatStatus;
import com.tiet.ticketing.dto.CheckoutRequest;
import com.tiet.ticketing.dto.HoldRequest;
import com.tiet.ticketing.dto.HoldResponse;
import com.tiet.ticketing.dto.SeatDelta;
import com.tiet.ticketing.exception.CheckoutRolledBackException;
import com.tiet.ticketing.exception.HoldExpiredException;
import com.tiet.ticketing.exception.PaymentDeclinedException;
import com.tiet.ticketing.exception.SeatUnavailableException;
import com.tiet.ticketing.lock.SeatLockManager;
import com.tiet.ticketing.repository.EventRepository;
import com.tiet.ticketing.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * End-to-end concurrency tests against the real service stack and a real database.
 * <p>
 * This is the evidence that the engine is conflict-free: many customers race for the same seat,
 * and the assertions check both the outcome each customer saw and the final database state.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:concurrency;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "ticketing.payment-latency=5ms",
        "ticketing.hold-ttl=10m",
        "ticketing.admin.password=test-only"
})
class ConcurrentBookingIT {

    private static final CheckoutRequest GOOD_CARD =
            new CheckoutRequest("Test Customer", "test@example.com", "4539578763621486", "123");

    @Autowired ReservationService reservationService;
    @Autowired SeatMapService seatMapService;
    @Autowired BookingCommitService commitService;
    @Autowired SeatRepository seatRepository;
    @Autowired EventRepository eventRepository;
    @Autowired SeatLockManager lockManager;
    @SpyBean PaymentGateway paymentGateway;

    private long eventId;

    @BeforeEach
    void loadFixture() {
        eventId = eventRepository.findAllByOrderByStartsAtAsc().get(0).getId();
        // Start each test from a clean lock table: the manager is a context-wide singleton, so
        // holds left behind by a previous test would skew the next one.
        lockManager.activeHoldsForEvent(eventId)
                .forEach((seatId, hold) -> lockManager.release(eventId, seatId, hold.holderId()));
        lockManager.sweepExpired();
    }

    @Test
    @DisplayName("100 customers race for one seat: exactly one booking is created")
    void oneSeatOneWinner() throws Exception {
        Seat target = firstAvailableSeat();
        int customers = 100;
        ExecutorService pool = Executors.newFixedThreadPool(customers);   // all 100 wait at the gate together
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(customers);
        AtomicInteger booked = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        Set<String> refs = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < customers; i++) {
            String holder = "race-" + i;
            pool.submit(() -> {
                try {
                    startGate.await();
                    HoldResponse hold = reservationService.hold(eventId,
                            new HoldRequest(List.of(target.getId())), holder);
                    if (!hold.success()) {
                        rejected.incrementAndGet();
                        return;
                    }
                    refs.add(reservationService.checkout(eventId, GOOD_CARD, holder));
                    booked.incrementAndGet();
                } catch (SeatUnavailableException | HoldExpiredException | CheckoutRolledBackException e) {
                    rejected.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(done.await(60, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(booked.get()).as("only one customer may book the seat").isEqualTo(1);
        assertThat(rejected.get()).isEqualTo(customers - 1);
        assertThat(refs).hasSize(1);

        Seat reloaded = seatRepository.findById(target.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(SeatStatus.BOOKED);
        assertThat(seatRepository.countTicketsForSeat(target.getId()))
                .as("exactly one ticket row per seat").isEqualTo(1);
        verify(paymentGateway, times(1)).charge(any(), any(), any());
        verify(paymentGateway, never()).refund(any(), any());
    }

    @Test
    @DisplayName("a full-house rush sells every seat exactly once and never charges a loser")
    void fullHouseRushNeverDoubleBooks() throws Exception {
        List<Seat> pool20 = availableSeats().subList(0, 20);
        List<Long> seatIds = pool20.stream().map(Seat::getId).toList();
        int customers = 60;
        ExecutorService pool = Executors.newFixedThreadPool(customers);   // all 60 wait at the gate together
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(customers);
        AtomicInteger booked = new AtomicInteger();
        AtomicInteger refunded = new AtomicInteger();

        for (int i = 0; i < customers; i++) {
            String holder = "rush-" + i;
            // Each customer tries two seats chosen so that selections overlap heavily.
            List<Long> wanted = List.of(seatIds.get(i % seatIds.size()),
                    seatIds.get((i + 7) % seatIds.size()));
            pool.submit(() -> {
                try {
                    startGate.await();
                    HoldResponse hold = reservationService.hold(eventId, new HoldRequest(wanted), holder);
                    if (hold.success()) {
                        reservationService.checkout(eventId, GOOD_CARD, holder);
                        booked.incrementAndGet();
                    }
                } catch (CheckoutRolledBackException e) {
                    refunded.incrementAndGet();
                } catch (SeatUnavailableException | HoldExpiredException e) {
                    // expected for losers, who were never charged
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(done.await(120, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(booked.get()).isPositive();
        assertThat(refunded.get()).as("the hold guarantees no one pays for a seat they lose").isZero();
        for (Long seatId : seatIds) {
            assertThat(seatRepository.countTicketsForSeat(seatId))
                    .as("seat %s must have at most one ticket", seatId)
                    .isLessThanOrEqualTo(1);
        }
        long soldSeats = seatIds.stream().mapToLong(seatRepository::countTicketsForSeat).sum();
        assertThat(soldSeats).as("tickets sold equals seats marked BOOKED")
                .isEqualTo(seatRepository.findByEventIdAndIdIn(eventId, seatIds).stream()
                        .filter(s -> s.getStatus() == SeatStatus.BOOKED).count());
        verify(paymentGateway, times(booked.get())).charge(any(), any(), any());
    }

    @Test
    @DisplayName("if a seat is sold behind a customer's back, their charge is refunded in full")
    void commitConflictIsRefunded() {
        Seat target = firstAvailableSeat();
        String victim = "victim";
        assertThat(reservationService.hold(eventId,
                new HoldRequest(List.of(target.getId())), victim).success()).isTrue();

        // Simulate the worst case: someone commits the seat without holding it (as if the
        // victim's hold had lapsed during a stalled payment). Only the database guard remains.
        commitService.commit(eventId, List.of(target.getId()),
                new CheckoutRequest("Intruder", "intruder@example.com", "4539578763621486", "123"),
                "TXN-INTRUDER", target.getPrice());

        assertThatThrownBy(() -> reservationService.checkout(eventId, GOOD_CARD, victim))
                .isInstanceOf(CheckoutRolledBackException.class)
                .hasMessageContaining("refunded in full")
                .extracting("code").isEqualTo("SEAT_TAKEN_REFUNDED");

        verify(paymentGateway, times(1)).refund(any(), eq(target.getPrice()));
        assertThat(seatRepository.countTicketsForSeat(target.getId())).isEqualTo(1);
        assertThat(lockManager.isHeldBy(eventId, target.getId(), victim))
                .as("the lost hold is cleaned up").isFalse();
    }

    @Test
    @DisplayName("a declined payment books nothing and keeps the hold for a retry")
    void declinedPaymentBooksNothing() {
        Seat target = firstAvailableSeat();
        String holder = "declined-customer";
        assertThat(reservationService.hold(eventId,
                new HoldRequest(List.of(target.getId())), holder).success()).isTrue();

        CheckoutRequest badCard = new CheckoutRequest("Broke Customer", "broke@example.com",
                "4539111111110000", "123");

        assertThatThrownBy(() -> reservationService.checkout(eventId, badCard, holder))
                .isInstanceOf(PaymentDeclinedException.class)
                .hasMessageContaining("insufficient funds");

        assertThat(seatRepository.findById(target.getId()).orElseThrow().getStatus())
                .isEqualTo(SeatStatus.AVAILABLE);
        assertThat(seatRepository.countTicketsForSeat(target.getId())).isZero();
        assertThat(lockManager.isHeldBy(eventId, target.getId(), holder))
                .as("hold survives a decline so the customer can retry").isTrue();
        verify(paymentGateway, never()).refund(any(), any());

        reservationService.abandon(eventId, holder);
    }

    @Test
    @DisplayName("checkout without a live hold is refused before any charge")
    void checkoutWithoutHoldIsRefused() {
        assertThatThrownBy(() -> reservationService.checkout(eventId, GOOD_CARD, "ghost-customer"))
                .isInstanceOf(HoldExpiredException.class);
        verify(paymentGateway, never()).charge(any(), any(), any());
    }

    @Test
    @DisplayName("abandoning a checkout returns the seats to sale immediately")
    void abandonReleasesSeats() {
        List<Long> wanted = availableSeats().subList(0, 3).stream().map(Seat::getId).toList();
        String holder = "window-shopper";

        assertThat(reservationService.hold(eventId, new HoldRequest(wanted), holder).success()).isTrue();
        assertThat(seatMapService.seatMap(eventId, holder).myHolds()).hasSize(3);

        reservationService.abandon(eventId, holder);

        assertThat(seatMapService.seatMap(eventId, holder).myHolds()).isEmpty();
        wanted.forEach(id -> assertThat(lockManager.isHeldBy(eventId, id, holder)).isFalse());
        // And the seats are immediately claimable by someone else.
        assertThat(reservationService.hold(eventId, new HoldRequest(wanted), "next-customer")
                .success()).isTrue();
        reservationService.abandon(eventId, "next-customer");
    }

    @Test
    @DisplayName("a live delta reports the current public state of just the changed seats")
    void deltaReflectsCurrentState() {
        List<Seat> free = availableSeats();
        Seat held = free.get(0);
        Seat untouched = free.get(1);
        reservationService.hold(eventId, new HoldRequest(List.of(held.getId())), "delta-viewer");

        SeatDelta delta = seatMapService.delta(eventId, List.of(held.getId(), untouched.getId()));

        assertThat(delta.seats()).extracting(SeatDelta.SeatState::id, SeatDelta.SeatState::s)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(held.getId(), SeatStatus.HELD),
                        org.assertj.core.groups.Tuple.tuple(untouched.getId(), SeatStatus.AVAILABLE));
        assertThat(delta.held()).isEqualTo(1);
        assertThat(delta.available() + delta.held() + delta.booked())
                .isEqualTo(seatRepository.countByEventId(eventId));

        reservationService.abandon(eventId, "delta-viewer");
    }

    private Seat firstAvailableSeat() {
        return availableSeats().get(0);
    }

    private List<Seat> availableSeats() {
        List<Seat> free = new ArrayList<>();
        var holds = lockManager.activeHoldsForEvent(eventId);
        for (Seat seat : seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId)) {
            if (seat.getStatus() == SeatStatus.AVAILABLE && !holds.containsKey(seat.getId())) {
                free.add(seat);
            }
        }
        assertThat(free).as("fixture must have free seats").isNotEmpty();
        return free;
    }
}
