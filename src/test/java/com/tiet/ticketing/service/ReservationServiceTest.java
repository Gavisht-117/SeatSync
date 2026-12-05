package com.tiet.ticketing.service;

import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.domain.Event;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatCategory;
import com.tiet.ticketing.dto.CheckoutRequest;
import com.tiet.ticketing.dto.HoldRequest;
import com.tiet.ticketing.exception.CheckoutRolledBackException;
import com.tiet.ticketing.exception.PaymentDeclinedException;
import com.tiet.ticketing.exception.SeatUnavailableException;
import com.tiet.ticketing.lock.SeatLockManager;
import com.tiet.ticketing.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Deterministic tests of the two failure windows the concurrency tests can only hit by chance:
 * a seat selling between the availability check and the lock, and a commit failing after the
 * card was charged.
 */
class ReservationServiceTest {

    private static final long EVENT = 1L;
    private static final long SEAT = 42L;
    private static final CheckoutRequest CARD =
            new CheckoutRequest("Asha", "asha@example.com", "4539578763621486", "123");

    private SeatRepository seatRepository;
    private BookingCommitService commitService;
    private SeatMapBroadcaster broadcaster;
    private PaymentGateway gateway;
    private SeatLockManager locks;
    private ReservationService service;

    @BeforeEach
    void setUp() {
        seatRepository = mock(SeatRepository.class);
        commitService = mock(BookingCommitService.class);
        broadcaster = mock(SeatMapBroadcaster.class);
        gateway = mock(PaymentGateway.class);
        SeatMapService seatMapService = mock(SeatMapService.class);
        when(seatMapService.requireEvent(EVENT)).thenReturn(new Event("Show", "Artist",
                com.tiet.ticketing.domain.EventType.CONCERT, "Hall", "Mumbai",
                LocalDateTime.now().plusDays(1), ""));

        locks = new SeatLockManager(Clock.systemUTC(), Duration.ofMinutes(10), 6);
        TicketingProperties props = new TicketingProperties();
        props.setPaymentLatency(Duration.ZERO);
        service = new ReservationService(seatRepository, seatMapService, commitService, locks,
                broadcaster, gateway, props);
    }

    @Test
    @DisplayName("a seat that sells between the check and the lock is released, not held")
    void seatSoldBeforeLockIsNotHeld() {
        Seat freeWhenChecked = seat();
        Seat soldByTheTimeWeLocked = seat();
        soldByTheTimeWeLocked.markBooked();
        when(seatRepository.findByEventIdAndIdIn(EVENT, List.of(SEAT)))
                .thenReturn(List.of(freeWhenChecked), List.of(soldByTheTimeWeLocked));

        assertThatThrownBy(() -> service.hold(EVENT, new HoldRequest(List.of(SEAT)), "late"))
                .isInstanceOf(SeatUnavailableException.class)
                .hasMessageContaining("A1");

        assertThat(locks.isHeldBy(EVENT, SEAT, "late")).as("the claim was undone").isFalse();
        assertThat(locks.activeHoldsForEvent(EVENT)).isEmpty();
        verify(broadcaster, never()).markChanged(anyLong(), anyCollection());
    }

    @Test
    @DisplayName("a commit conflict after payment triggers a full refund and says so")
    void commitConflictRefunds() {
        holdSeat("asha");
        when(gateway.charge(anyString(), anyString(), any())).thenReturn("TXN-1");
        when(commitService.commit(anyLong(), anyList(), any(), anyString(), any()))
                .thenThrow(new SeatUnavailableException(List.of("A1")));

        assertThatThrownBy(() -> service.checkout(EVENT, CARD, "asha"))
                .isInstanceOfSatisfying(CheckoutRolledBackException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("SEAT_TAKEN_REFUNDED");
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("Rs 6,000", "TXN-1", "refunded in full");
                });

        verify(gateway).refund("TXN-1", new BigDecimal("6000"));
        assertThat(service.getRefundsIssued()).isEqualTo(1);
        assertThat(locks.isHeldBy(EVENT, SEAT, "asha")).isFalse();
    }

    @Test
    @DisplayName("an infrastructure failure after payment is refunded and reported as 503")
    void infrastructureFailureRefunds() {
        holdSeat("asha");
        when(gateway.charge(anyString(), anyString(), any())).thenReturn("TXN-2");
        when(commitService.commit(anyLong(), anyList(), any(), anyString(), any()))
                .thenThrow(new IllegalStateException("database unavailable"));

        assertThatThrownBy(() -> service.checkout(EVENT, CARD, "asha"))
                .isInstanceOfSatisfying(CheckoutRolledBackException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("BOOKING_FAILED_REFUNDED");
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
        verify(gateway).refund(eq("TXN-2"), any());
    }

    @Test
    @DisplayName("if the refund itself fails, the customer is never told their money is back")
    void failedRefundIsNotReportedAsRefunded() {
        holdSeat("asha");
        when(gateway.charge(anyString(), anyString(), any())).thenReturn("TXN-3");
        when(commitService.commit(anyLong(), anyList(), any(), anyString(), any()))
                .thenThrow(new SeatUnavailableException(List.of("A1")));
        doThrow(new IllegalStateException("gateway down")).when(gateway).refund(anyString(), any());

        assertThatThrownBy(() -> service.checkout(EVENT, CARD, "asha"))
                .isInstanceOfSatisfying(CheckoutRolledBackException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("REFUND_PENDING");
                    assertThat(e.getMessage()).contains("manual refund").doesNotContain("refunded in full");
                });
        assertThat(service.getRefundsIssued()).isZero();
    }

    @Test
    @DisplayName("a declined card is never committed and never refunded")
    void declineStopsBeforeCommit() {
        holdSeat("asha");
        when(gateway.charge(anyString(), anyString(), any()))
                .thenThrow(new PaymentDeclinedException("insufficient funds"));

        assertThatThrownBy(() -> service.checkout(EVENT, CARD, "asha"))
                .isInstanceOf(PaymentDeclinedException.class);

        verify(commitService, never()).commit(anyLong(), anyList(), any(), anyString(), any());
        verify(gateway, never()).refund(anyString(), any());
        assertThat(locks.isHeldBy(EVENT, SEAT, "asha")).as("kept for a retry").isTrue();
    }

    private void holdSeat(String holder) {
        when(seatRepository.findByEventIdAndIdIn(EVENT, List.of(SEAT))).thenReturn(List.of(seat()));
        assertThat(service.hold(EVENT, new HoldRequest(List.of(SEAT)), holder).success()).isTrue();
    }

    private static Seat seat() {
        Seat seat = new Seat(null, "A", 1, SeatCategory.VIP);
        ReflectionTestUtils.setField(seat, "id", SEAT);
        return seat;
    }
}
