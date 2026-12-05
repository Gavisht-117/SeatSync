package com.tiet.ticketing.service;

import com.tiet.ticketing.dto.SeatDelta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Drains the seats marked as changed and pushes one coalesced delta per event.
 * <p>
 * Runs every {@code ticketing.broadcast-interval} (200 ms by default), so a viewer sees another
 * customer's hold within a fifth of a second, while the server does one small query per busy
 * event per tick regardless of how many holds happened or how many people are watching.
 */
@Component
public class SeatUpdatePublisher {

    private static final Logger log = LoggerFactory.getLogger(SeatUpdatePublisher.class);

    private final SeatMapBroadcaster broadcaster;
    private final SeatMapService seatMapService;
    private final AtomicLong deltasPublished = new AtomicLong();

    public SeatUpdatePublisher(SeatMapBroadcaster broadcaster, SeatMapService seatMapService) {
        this.broadcaster = broadcaster;
        this.seatMapService = seatMapService;
    }

    @Scheduled(fixedDelayString = "${ticketing.broadcast-interval:PT0.2S}")
    public void flush() {
        Map<Long, Set<Long>> batch = broadcaster.drainPending();
        for (Map.Entry<Long, Set<Long>> entry : batch.entrySet()) {
            long eventId = entry.getKey();
            if (!broadcaster.hasListeners(eventId)) {
                continue; // nobody is watching; a fresh viewer loads a full snapshot anyway
            }
            try {
                SeatDelta delta = seatMapService.delta(eventId, entry.getValue());
                broadcaster.publish(eventId, delta);
                deltasPublished.incrementAndGet();
            } catch (RuntimeException e) {
                // A failed push must never kill the scheduler; viewers resync on their own.
                log.warn("Could not publish seat delta for event {}: {}", eventId, e.getMessage());
            }
        }
    }

    /** Every 15 seconds, prune viewers whose browser has gone away. */
    @Scheduled(fixedDelayString = "${ticketing.heartbeat-interval:PT15S}")
    public void heartbeat() {
        int removed = broadcaster.heartbeat();
        if (removed > 0) {
            log.debug("Pruned {} closed seat-map stream(s)", removed);
        }
    }

    public long getDeltasPublished() {
        return deltasPublished.get();
    }
}
