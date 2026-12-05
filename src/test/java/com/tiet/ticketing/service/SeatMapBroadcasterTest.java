package com.tiet.ticketing.service;

import com.tiet.ticketing.dto.SeatDelta;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

class SeatMapBroadcasterTest {

    @Test
    @DisplayName("marks made while the publisher drains are never lost")
    void noMarkIsLostBetweenAddAndDrain() throws Exception {
        SeatMapBroadcaster broadcaster = new SeatMapBroadcaster();
        int writers = 8;
        int marksPerWriter = 5_000;
        ExecutorService pool = Executors.newFixedThreadPool(writers + 1);
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch writersDone = new CountDownLatch(writers);
        AtomicBoolean stop = new AtomicBoolean();
        Set<Long> drained = new HashSet<>();

        for (int w = 0; w < writers; w++) {
            long base = (long) w * marksPerWriter;
            pool.submit(() -> {
                try {
                    startGate.await();
                    for (long i = 0; i < marksPerWriter; i++) {
                        broadcaster.markChanged(1L, List.of(base + i));
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    writersDone.countDown();
                }
            });
        }
        // The publisher drains continuously while the writers are still marking.
        pool.submit(() -> {
            while (!stop.get()) {
                broadcaster.drainPending().values().forEach(set -> {
                    synchronized (drained) {
                        drained.addAll(set);
                    }
                });
            }
        });

        startGate.countDown();
        assertThat(writersDone.await(30, TimeUnit.SECONDS)).isTrue();
        stop.set(true);
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        broadcaster.drainPending().values().forEach(drained::addAll); // whatever is left

        Set<Long> expected = LongStream.range(0, (long) writers * marksPerWriter)
                .boxed().collect(Collectors.toSet());
        assertThat(drained).hasSameSizeAs(expected).containsAll(expected);
    }

    @Test
    @DisplayName("repeated changes to the same seat coalesce into one entry")
    void changesCoalesce() {
        SeatMapBroadcaster broadcaster = new SeatMapBroadcaster();
        for (int i = 0; i < 100; i++) {
            broadcaster.markChanged(7L, List.of(1L, 2L));
        }

        Map<Long, Set<Long>> batch = broadcaster.drainPending();

        assertThat(batch).containsOnlyKeys(7L);
        assertThat(batch.get(7L)).containsExactlyInAnyOrder(1L, 2L);
        assertThat(broadcaster.drainPending()).isEmpty();
    }

    @Test
    @DisplayName("the heartbeat removes viewers whose connection has gone away")
    void heartbeatPrunesDeadViewers() {
        SeatMapBroadcaster broadcaster = new SeatMapBroadcaster();
        org.springframework.web.servlet.mvc.method.annotation.SseEmitter emitter = broadcaster.subscribe(1L);
        emitter.complete();   // the browser has gone; the next write to it fails

        assertThat(broadcaster.heartbeat()).isEqualTo(1);
        assertThat(broadcaster.listenerCount()).isZero();
    }

    @Test
    @DisplayName("each published delta gets the next version for its event")
    void versionsIncreasePerEvent() {
        SeatMapBroadcaster broadcaster = new SeatMapBroadcaster();
        SeatDelta empty = new SeatDelta(0, List.of(), 0, 0, 0);

        assertThat(broadcaster.publish(1L, empty).v()).isEqualTo(1);
        assertThat(broadcaster.publish(1L, empty).v()).isEqualTo(2);
        assertThat(broadcaster.publish(2L, empty).v()).isEqualTo(1);
        assertThat(broadcaster.version(1L)).isEqualTo(2);
    }
}
