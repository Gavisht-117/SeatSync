package com.tiet.ticketing.service;

import com.tiet.ticketing.dto.SeatDelta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Live seat-map fan-out over Server-Sent Events.
 * <p>
 * The naive design, "tell every browser something changed and let it re-download the map",
 * collapses under exactly the load this project is about: with V viewers and H holds per second
 * the server serves V x H full seat maps per second. Instead, writers only <em>mark</em> the
 * seats they changed ({@link #markChanged}); a scheduled publisher drains the marks a few times a
 * second, resolves the current state of just those seats once, and pushes one small delta to all
 * viewers. A burst of a thousand holds becomes a handful of messages, and no browser re-fetches.
 * <p>
 * Emitters are kept in a {@link CopyOnWriteArrayList} per event: sends are frequent and lock-free,
 * subscribe and unsubscribe are rare.
 */
@Component
public class SeatMapBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SeatMapBroadcaster.class);

    private final Map<Long, List<SseEmitter>> listeners = new ConcurrentHashMap<>();
    private final Map<Long, AtomicLong> versions = new ConcurrentHashMap<>();
    /**
     * Seats changed since the last publish, per event. The inner set is a plain {@link HashSet}
     * that is only ever touched inside {@code compute} or after being removed from the map, so the
     * per-key lock of {@link ConcurrentHashMap} makes "add" and "drain" linearizable and no mark is
     * ever lost between them.
     */
    private final ConcurrentMap<Long, Set<Long>> pending = new ConcurrentHashMap<>();

    /** Registers a browser for live updates on one event. */
    public SseEmitter subscribe(long eventId) {
        SseEmitter emitter = new SseEmitter(0L); // never time out
        List<SseEmitter> bucket = listeners.computeIfAbsent(eventId, id -> new CopyOnWriteArrayList<>());
        bucket.add(emitter);
        emitter.onCompletion(() -> bucket.remove(emitter));
        emitter.onTimeout(() -> bucket.remove(emitter));
        emitter.onError(e -> bucket.remove(emitter));
        try {
            emitter.send(SseEmitter.event().name("hello").data(Map.of("v", version(eventId))));
        } catch (IOException e) {
            bucket.remove(emitter);
        }
        return emitter;
    }

    /** Records that these seats changed. Cheap and non-blocking; called on every write path. */
    public void markChanged(long eventId, Collection<Long> seatIds) {
        if (seatIds.isEmpty()) {
            return;
        }
        pending.compute(eventId, (id, set) -> {
            Set<Long> target = set == null ? new HashSet<>() : set;
            target.addAll(seatIds);
            return target;
        });
    }

    /** Atomically takes every pending mark, leaving the table empty for the next round. */
    public Map<Long, Set<Long>> drainPending() {
        Map<Long, Set<Long>> drained = new HashMap<>();
        for (Long eventId : pending.keySet()) {
            Set<Long> seats = pending.remove(eventId);
            if (seats != null && !seats.isEmpty()) {
                drained.put(eventId, seats);
            }
        }
        return drained;
    }

    /** Stamps the delta with the next version for its event and sends it to every viewer. */
    public SeatDelta publish(long eventId, SeatDelta delta) {
        long version = versions.computeIfAbsent(eventId, id -> new AtomicLong()).incrementAndGet();
        SeatDelta stamped = delta.withVersion(version);
        List<SseEmitter> bucket = listeners.get(eventId);
        if (bucket == null) {
            return stamped;
        }
        for (SseEmitter emitter : bucket) {
            try {
                emitter.send(SseEmitter.event().name("seats").data(stamped, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                // Browser closed the tab; drop it quietly.
                bucket.remove(emitter);
                log.debug("Dropped dead SSE emitter for event {}", eventId);
            }
        }
        return stamped;
    }

    /**
     * Sends an SSE comment line to every viewer. A browser that closed its tab is only noticed
     * when a write to it fails, so without this a quiet event would keep counting viewers that
     * left long ago. It also stops proxies from closing an idle stream.
     *
     * @return the number of dead connections removed
     */
    public int heartbeat() {
        int removed = 0;
        for (List<SseEmitter> bucket : listeners.values()) {
            for (SseEmitter emitter : bucket) {
                try {
                    emitter.send(SseEmitter.event().comment("keep-alive"));
                } catch (Exception e) {
                    bucket.remove(emitter);
                    removed++;
                }
            }
        }
        return removed;
    }

    public boolean hasListeners(long eventId) {
        List<SseEmitter> bucket = listeners.get(eventId);
        return bucket != null && !bucket.isEmpty();
    }

    public long version(long eventId) {
        return versions.computeIfAbsent(eventId, id -> new AtomicLong()).get();
    }

    public int listenerCount() {
        return listeners.values().stream().mapToInt(List::size).sum();
    }
}
