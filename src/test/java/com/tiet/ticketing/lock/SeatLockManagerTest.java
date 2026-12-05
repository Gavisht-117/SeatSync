package com.tiet.ticketing.lock;

import com.tiet.ticketing.exception.HoldLimitExceededException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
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

/**
 * Unit tests for the lock table, including the headline race condition.
 */
class SeatLockManagerTest {

    private static final long EVENT = 1L;

    /** Clock whose instant can be advanced by the test, so TTL behaviour needs no sleeping. */
    private static final class TestClock extends Clock {
        private Instant now = Instant.parse("2026-11-23T10:00:00Z");

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }

        void advance(Duration d) { now = now.plus(d); }
    }

    private SeatLockManager manager(TestClock clock) {
        return new SeatLockManager(clock, Duration.ofMinutes(10), 6);
    }

    @Test
    @DisplayName("exactly one of 200 threads wins the same seat")
    void onlyOneThreadWinsTheSameSeat() throws Exception {
        SeatLockManager locks = manager(new TestClock());
        int threads = 200;
        // One worker per customer, so all 200 are parked at the start gate and released together.
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(threads);
        AtomicInteger winners = new AtomicInteger();
        Set<String> winningHolders = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < threads; i++) {
            String holder = "customer-" + i;
            pool.submit(() -> {
                try {
                    startGate.await(); // release every thread at the same moment
                    HoldOutcome outcome = locks.acquire(EVENT, List.of(42L), holder);
                    if (outcome.isSuccess()) {
                        winners.incrementAndGet();
                        winningHolders.add(holder);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    finished.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(finished.await(20, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(winners.get()).as("exactly one customer may hold a seat").isEqualTo(1);
        assertThat(locks.activeHoldsForEvent(EVENT)).hasSize(1);
        String winner = winningHolders.iterator().next();
        assertThat(locks.isHeldBy(EVENT, 42L, winner)).isTrue();
    }

    @Test
    @DisplayName("a group booking is all-or-nothing")
    void partialClaimsAreRolledBack() {
        SeatLockManager locks = manager(new TestClock());
        locks.acquire(EVENT, List.of(3L), "alice");

        // Bob wants 1, 2 and 3; seat 3 is Alice's, so he must end up holding nothing at all.
        HoldOutcome outcome = locks.acquire(EVENT, List.of(1L, 2L, 3L), "bob");

        assertThat(outcome.isSuccess()).isFalse();
        assertThat(outcome.conflicts()).containsExactly(3L);
        assertThat(outcome.claimed()).isEmpty();
        assertThat(locks.holdsOf(EVENT, "bob")).isEmpty();
        assertThat(locks.isHeldBy(EVENT, 1L, "bob")).isFalse();
        assertThat(locks.isHeldBy(EVENT, 2L, "bob")).isFalse();
    }

    @Test
    @DisplayName("the outcome separates seats claimed now from seats already held")
    void claimedListsOnlyNewSeats() {
        SeatLockManager locks = manager(new TestClock());
        locks.acquire(EVENT, List.of(1L), "alice");

        HoldOutcome second = locks.acquire(EVENT, List.of(1L, 2L), "alice");

        assertThat(second.held()).extracting(SeatHold::seatId).containsExactly(1L, 2L);
        assertThat(second.claimed()).extracting(SeatHold::seatId).containsExactly(2L);
    }

    @Test
    @DisplayName("an expired hold frees the seat for the next customer")
    void expiredHoldsAreReclaimed() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        locks.acquire(EVENT, List.of(7L), "alice");
        assertThat(locks.isHeldBy(EVENT, 7L, "alice")).isTrue();

        clock.advance(Duration.ofMinutes(10).plusSeconds(1));

        assertThat(locks.isHeldBy(EVENT, 7L, "alice")).isFalse();
        assertThat(locks.acquire(EVENT, List.of(7L), "bob").isSuccess()).isTrue();
        assertThat(locks.isHeldBy(EVENT, 7L, "bob")).isTrue();
    }

    @Test
    @DisplayName("the sweeper removes only genuinely expired holds")
    void sweepRemovesExpiredOnly() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        locks.acquire(EVENT, List.of(1L), "alice");
        clock.advance(Duration.ofMinutes(9));
        locks.acquire(EVENT, List.of(2L), "bob");
        clock.advance(Duration.ofMinutes(1).plusSeconds(1)); // Alice expired, Bob still live

        List<SeatHold> released = locks.sweepExpired();

        assertThat(released).singleElement()
                .satisfies(h -> assertThat(h.holderId()).isEqualTo("alice"));
        assertThat(locks.isHeldBy(EVENT, 2L, "bob")).isTrue();
    }

    @Test
    @DisplayName("the per-customer seat limit cannot be exceeded, even across parallel requests")
    void seatLimitIsEnforcedUnderConcurrency() throws Exception {
        SeatLockManager locks = manager(new TestClock());
        ExecutorService pool = Executors.newFixedThreadPool(10);   // one thread per request
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(10);
        AtomicInteger rejected = new AtomicInteger();

        // One greedy customer fires 10 parallel single-seat requests; the limit is 6.
        for (int seat = 1; seat <= 10; seat++) {
            long seatId = seat;
            pool.submit(() -> {
                try {
                    startGate.await();
                    locks.acquire(EVENT, List.of(seatId), "greedy");
                } catch (HoldLimitExceededException e) {
                    rejected.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    finished.countDown();
                }
            });
        }

        startGate.countDown();
        assertThat(finished.await(20, TimeUnit.SECONDS)).isTrue();
        pool.shutdownNow();

        assertThat(locks.holdsOf(EVENT, "greedy")).hasSize(6);
        assertThat(rejected.get()).isEqualTo(4);
    }

    @Test
    @DisplayName("holds on one event are invisible to another, so a hot event cannot slow the rest")
    void eventsArePartitioned() {
        SeatLockManager locks = manager(new TestClock());
        locks.acquire(1L, List.of(10L, 11L), "alice");
        locks.acquire(2L, List.of(500L), "bob");

        assertThat(locks.activeHoldsForEvent(1L)).containsOnlyKeys(10L, 11L);
        assertThat(locks.activeHoldsForEvent(2L)).containsOnlyKeys(500L);
        assertThat(locks.activeHoldsForEvent(3L)).isEmpty();
        assertThat(locks.isHeldBy(2L, 10L, "alice")).as("wrong event").isFalse();
        assertThat(locks.allActiveHolds()).hasSize(3);
    }

    @Test
    @DisplayName("adding a seat does not restart the checkout countdown")
    void addingASeatKeepsTheOriginalDeadline() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        locks.acquire(EVENT, List.of(1L), "alice");
        clock.advance(Duration.ofMinutes(4));
        locks.acquire(EVENT, List.of(2L), "alice");

        List<SeatHold> holds = locks.holdsOf(EVENT, "alice");
        assertThat(holds).hasSize(2);
        assertThat(holds).allSatisfy(h ->
                assertThat(h.secondsRemaining(clock.instant())).isEqualTo(360));
    }

    @Test
    @DisplayName("checkout extends a hold that would expire mid-payment")
    void checkoutExtendsTheHold() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        locks.acquire(EVENT, List.of(5L), "alice");
        clock.advance(Duration.ofMinutes(9).plusSeconds(55)); // 5 seconds left

        List<SeatHold> extended = locks.extendForCheckout(EVENT, "alice", Duration.ofSeconds(30));

        assertThat(extended).hasSize(1);
        assertThat(extended.get(0).secondsRemaining(clock.instant())).isEqualTo(30);
    }

    @Test
    @DisplayName("checkout cannot revive an already expired hold")
    void checkoutDoesNotReviveExpiredHolds() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        locks.acquire(EVENT, List.of(5L), "alice");
        clock.advance(Duration.ofMinutes(11));

        assertThat(locks.extendForCheckout(EVENT, "alice", Duration.ofSeconds(30))).isEmpty();
    }

    @Test
    @DisplayName("a customer cannot release another customer's seat")
    void releaseIsOwnershipChecked() {
        SeatLockManager locks = manager(new TestClock());
        locks.acquire(EVENT, List.of(9L), "alice");

        assertThat(locks.release(EVENT, 9L, "mallory")).isNull();
        assertThat(locks.isHeldBy(EVENT, 9L, "alice")).isTrue();

        assertThat(locks.release(EVENT, 9L, "alice")).isNotNull();
        assertThat(locks.isHeldBy(EVENT, 9L, "alice")).isFalse();
    }

    @Test
    @DisplayName("releaseExact leaves a seat alone once someone else has re-claimed it")
    void releaseExactRespectsNewOwner() {
        TestClock clock = new TestClock();
        SeatLockManager locks = manager(clock);
        List<SeatHold> aliceHolds = locks.acquire(EVENT, List.of(4L), "alice").held();
        clock.advance(Duration.ofMinutes(11));
        locks.acquire(EVENT, List.of(4L), "bob");

        locks.releaseExact(aliceHolds);

        assertThat(locks.isHeldBy(EVENT, 4L, "bob")).isTrue();
    }

    @Test
    @DisplayName("holding more than the limit in one request is rejected outright")
    void oversizedRequestIsRejected() {
        SeatLockManager locks = manager(new TestClock());
        assertThatThrownBy(() -> locks.acquire(EVENT, List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), "alice"))
                .isInstanceOf(HoldLimitExceededException.class)
                .hasMessageContaining("at most 6");
        assertThat(locks.activeHoldsForEvent(EVENT)).isEmpty();
    }
}
