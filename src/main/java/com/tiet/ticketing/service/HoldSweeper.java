package com.tiet.ticketing.service;

import com.tiet.ticketing.lock.SeatHold;
import com.tiet.ticketing.lock.SeatLockManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * Background task that physically removes expired seat holds and marks those seats as changed so
 * the next live update tells every viewer they are free again. Expiry is already honoured on
 * read, so this sweep is about reclaiming memory and pushing the update; correctness does not
 * depend on it running on time.
 */
@Component
public class HoldSweeper {

    private static final Logger log = LoggerFactory.getLogger(HoldSweeper.class);

    private final SeatLockManager lockManager;
    private final SeatMapBroadcaster broadcaster;
    private final AtomicLong totalReleased = new AtomicLong();

    public HoldSweeper(SeatLockManager lockManager, SeatMapBroadcaster broadcaster) {
        this.lockManager = lockManager;
        this.broadcaster = broadcaster;
    }

    @Scheduled(fixedDelayString = "${ticketing.sweep-interval:PT5S}")
    public void sweep() {
        List<SeatHold> released = lockManager.sweepExpired();
        if (released.isEmpty()) {
            return;
        }
        totalReleased.addAndGet(released.size());
        Map<Long, List<Long>> byEvent = released.stream().collect(Collectors.groupingBy(
                SeatHold::eventId, Collectors.mapping(SeatHold::seatId, Collectors.toList())));
        byEvent.forEach(broadcaster::markChanged);
        log.info("Released {} expired hold(s) across {} event(s)", released.size(), byEvent.size());
    }

    public long getTotalReleased() {
        return totalReleased.get();
    }
}
