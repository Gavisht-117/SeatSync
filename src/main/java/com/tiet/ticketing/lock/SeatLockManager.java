package com.tiet.ticketing.lock;

import com.tiet.ticketing.exception.HoldLimitExceededException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Lock-free, in-memory seat lock table: the first line of defence against double booking.
 * <p>
 * Holds are partitioned by event, and within an event every seat maps to at most one
 * {@link SeatHold}. Claims use {@link ConcurrentHashMap#compute}, which runs atomically per key, so
 * when thousands of threads race for the same seat exactly one wins without any global lock.
 * Partitioning means a sold-out rush on one event never slows down lookups for another.
 * <p>
 * Holds expire after a fixed TTL; expired holds are treated as free immediately and physically
 * removed by {@link #sweepExpired()}.
 * <p>
 * The "max seats per customer" rule spans several map entries, so per-key atomicity cannot
 * enforce it. Requests from the same customer are therefore serialised on a lock taken from a
 * fixed array of stripes chosen by hashing the holder id. Memory stays bounded however many
 * sessions arrive (a map of one lock per session would grow forever), the same customer always
 * maps to the same stripe, and two different customers only wait for each other in the rare case
 * that they share a stripe, for a few microseconds.
 * <p>
 * This class is plain Java (no Spring) so it can be unit tested with a fixed {@link Clock}.
 */
public class SeatLockManager {

    private static final int STRIPES = 256;

    private final ConcurrentMap<Long, ConcurrentMap<Long, SeatHold>> holdsByEvent = new ConcurrentHashMap<>();
    private final ReentrantLock[] holderStripes = new ReentrantLock[STRIPES];
    private final Clock clock;
    private final Duration ttl;
    private final int maxSeatsPerHolder;

    public SeatLockManager(Clock clock, Duration ttl, int maxSeatsPerHolder) {
        this.clock = Objects.requireNonNull(clock);
        this.ttl = Objects.requireNonNull(ttl);
        this.maxSeatsPerHolder = maxSeatsPerHolder;
        for (int i = 0; i < STRIPES; i++) {
            holderStripes[i] = new ReentrantLock();
        }
    }

    /**
     * Atomically tries to lock every requested seat for {@code holderId}. Either all new seats are
     * locked, or none are (any partial claims are rolled back). Seats the caller already holds are
     * kept as they are. All holds of one customer for one event share a single deadline, so the
     * checkout countdown does not restart when a seat is added.
     *
     * @throws HoldLimitExceededException if the customer would exceed the per-customer limit
     */
    public HoldOutcome acquire(long eventId, Collection<Long> seatIds, String holderId) {
        List<Long> requested = seatIds.stream().distinct().sorted().toList();
        ConcurrentMap<Long, SeatHold> table = table(eventId);
        ReentrantLock holderLock = stripeFor(holderId);
        holderLock.lock();
        try {
            Instant now = clock.instant();
            List<SeatHold> mine = activeHoldsOf(table, holderId, now);
            Map<Long, SeatHold> mineBySeat = mine.stream()
                    .collect(Collectors.toMap(SeatHold::seatId, h -> h));

            List<Long> fresh = requested.stream().filter(id -> !mineBySeat.containsKey(id)).toList();
            if (mine.size() + fresh.size() > maxSeatsPerHolder) {
                throw new HoldLimitExceededException(maxSeatsPerHolder);
            }

            Instant deadline = mine.stream().map(SeatHold::expiresAt)
                    .min(Comparator.naturalOrder())
                    .orElse(now.plus(ttl));

            List<SeatHold> claimed = new ArrayList<>();
            List<Long> conflicts = new ArrayList<>();
            for (Long seatId : fresh) {
                SeatHold candidate = new SeatHold(seatId, eventId, holderId, now, deadline);
                // Atomic per-key check-and-set: free (absent or expired) -> ours, otherwise unchanged.
                SeatHold winner = table.compute(seatId, (id, existing) ->
                        existing == null || existing.isExpired(now) ? candidate : existing);
                if (winner == candidate) {
                    claimed.add(candidate);
                } else {
                    conflicts.add(seatId);
                }
            }

            if (!conflicts.isEmpty()) {
                // Roll back the partial claim so a group booking is all-or-nothing.
                claimed.forEach(h -> table.remove(h.seatId(), h));
                return new HoldOutcome(List.of(), List.of(), conflicts);
            }

            List<SeatHold> all = new ArrayList<>(mine);
            all.addAll(claimed);
            all.sort(Comparator.comparingLong(SeatHold::seatId));
            return new HoldOutcome(all, List.copyOf(claimed), List.of());
        } finally {
            holderLock.unlock();
        }
    }

    /**
     * Releases one seat if (and only if) it is held by {@code holderId}.
     *
     * @return the released hold, or {@code null} if the caller did not hold the seat
     */
    public SeatHold release(long eventId, long seatId, String holderId) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        if (table == null) {
            return null;
        }
        SeatHold current = table.get(seatId);
        if (current != null && current.isOwnedBy(holderId) && table.remove(seatId, current)) {
            return current;
        }
        return null;
    }

    /** Releases every seat the customer holds for the event (checkout abandoned). */
    public List<SeatHold> releaseAll(long eventId, String holderId) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        if (table == null) {
            return List.of();
        }
        List<SeatHold> released = new ArrayList<>();
        for (SeatHold hold : table.values()) {
            if (hold.isOwnedBy(holderId) && table.remove(hold.seatId(), hold)) {
                released.add(hold);
            }
        }
        return released;
    }

    /**
     * Releases the given holds if their seats are still held by the same customer. Used after a
     * commit, and to undo a claim whose seats turned out to be sold already. A seat that has since
     * been re-claimed by a different customer is left untouched.
     */
    public void releaseExact(Collection<SeatHold> holds) {
        for (SeatHold hold : holds) {
            ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(hold.eventId());
            if (table != null) {
                table.computeIfPresent(hold.seatId(),
                        (id, current) -> current.isOwnedBy(hold.holderId()) ? null : current);
            }
        }
    }

    /**
     * Pushes the deadline of a customer's holds out by at least {@code grace}, so a hold cannot
     * expire while the payment gateway is processing. Expired holds are not revived.
     *
     * @return the customer's live holds after extension (empty if none were live)
     */
    public List<SeatHold> extendForCheckout(long eventId, String holderId, Duration grace) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        if (table == null) {
            return List.of();
        }
        Instant now = clock.instant();
        Instant minimum = now.plus(grace);
        List<SeatHold> extended = new ArrayList<>();
        for (SeatHold hold : activeHoldsOf(table, holderId, now)) {
            SeatHold updated = table.computeIfPresent(hold.seatId(), (id, current) ->
                    current.isOwnedBy(holderId) && !current.isExpired(now) && current.expiresAt().isBefore(minimum)
                            ? current.withExpiry(minimum) : current);
            if (updated != null && updated.isOwnedBy(holderId) && !updated.isExpired(now)) {
                extended.add(updated);
            }
        }
        extended.sort(Comparator.comparingLong(SeatHold::seatId));
        return extended;
    }

    /** @return true if {@code holderId} currently holds a non-expired lock on the seat. */
    public boolean isHeldBy(long eventId, long seatId, String holderId) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        if (table == null) {
            return false;
        }
        SeatHold hold = table.get(seatId);
        return hold != null && hold.isOwnedBy(holderId) && !hold.isExpired(clock.instant());
    }

    /** Live holds of one customer for one event, ordered by seat id. */
    public List<SeatHold> holdsOf(long eventId, String holderId) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        return table == null ? List.of() : activeHoldsOf(table, holderId, clock.instant());
    }

    /** Snapshot of all live holds for an event keyed by seat id. Cost is O(holds on that event). */
    public Map<Long, SeatHold> activeHoldsForEvent(long eventId) {
        ConcurrentMap<Long, SeatHold> table = holdsByEvent.get(eventId);
        if (table == null) {
            return Map.of();
        }
        Instant now = clock.instant();
        return table.values().stream()
                .filter(h -> !h.isExpired(now))
                .collect(Collectors.toMap(SeatHold::seatId, h -> h));
    }

    /** Snapshot of every live hold in the system, soonest expiry first. */
    public List<SeatHold> allActiveHolds() {
        Instant now = clock.instant();
        return holdsByEvent.values().stream()
                .flatMap(table -> table.values().stream())
                .filter(h -> !h.isExpired(now))
                .sorted(Comparator.comparing(SeatHold::expiresAt))
                .toList();
    }

    /**
     * Removes all expired holds. Uses conditional {@code remove(key, value)} so a hold that was
     * re-claimed by another customer between the read and the remove is never deleted by mistake.
     *
     * @return the holds that were released
     */
    public List<SeatHold> sweepExpired() {
        Instant now = clock.instant();
        List<SeatHold> released = new ArrayList<>();
        for (ConcurrentMap<Long, SeatHold> table : holdsByEvent.values()) {
            for (Map.Entry<Long, SeatHold> entry : table.entrySet()) {
                SeatHold hold = entry.getValue();
                if (hold.isExpired(now) && table.remove(entry.getKey(), hold)) {
                    released.add(hold);
                }
            }
        }
        return released;
    }

    public Instant now() {
        return clock.instant();
    }

    public Duration getTtl() {
        return ttl;
    }

    public int getMaxSeatsPerHolder() {
        return maxSeatsPerHolder;
    }

    private ConcurrentMap<Long, SeatHold> table(long eventId) {
        return holdsByEvent.computeIfAbsent(eventId, id -> new ConcurrentHashMap<>());
    }

    private ReentrantLock stripeFor(String holderId) {
        return holderStripes[(holderId.hashCode() & 0x7fffffff) % STRIPES];
    }

    private static List<SeatHold> activeHoldsOf(Map<Long, SeatHold> table, String holderId, Instant now) {
        return table.values().stream()
                .filter(h -> h.isOwnedBy(holderId) && !h.isExpired(now))
                .sorted(Comparator.comparingLong(SeatHold::seatId))
                .toList();
    }
}
