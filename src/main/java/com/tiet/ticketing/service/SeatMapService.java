package com.tiet.ticketing.service;

import com.tiet.ticketing.domain.Event;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatStatus;
import com.tiet.ticketing.dto.EventSummary;
import com.tiet.ticketing.dto.SeatDelta;
import com.tiet.ticketing.dto.SeatMapView;
import com.tiet.ticketing.dto.SeatView;
import com.tiet.ticketing.exception.ResourceNotFoundException;
import com.tiet.ticketing.lock.SeatHold;
import com.tiet.ticketing.lock.SeatLockManager;
import com.tiet.ticketing.repository.EventRepository;
import com.tiet.ticketing.repository.SeatRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the read model of the seat map by merging two sources of truth:
 * persisted seat rows (AVAILABLE / BOOKED) and the in-memory lock table (HELD).
 */
@Service
public class SeatMapService {

    private final EventRepository eventRepository;
    private final SeatRepository seatRepository;
    private final SeatLockManager lockManager;
    private final SeatMapBroadcaster broadcaster;

    public SeatMapService(EventRepository eventRepository, SeatRepository seatRepository,
                          SeatLockManager lockManager, SeatMapBroadcaster broadcaster) {
        this.eventRepository = eventRepository;
        this.seatRepository = seatRepository;
        this.lockManager = lockManager;
        this.broadcaster = broadcaster;
    }

    @Transactional(readOnly = true)
    public List<EventSummary> listEvents() {
        Map<Long, Map<SeatStatus, Long>> counts = new HashMap<>();
        for (Object[] row : seatRepository.countGroupedByEventAndStatus()) {
            counts.computeIfAbsent((Long) row[0], id -> new HashMap<>())
                    .put((SeatStatus) row[1], (Long) row[2]);
        }

        List<EventSummary> summaries = new ArrayList<>();
        for (Event event : eventRepository.findAllByOrderByStartsAtAsc()) {
            Map<SeatStatus, Long> byStatus = counts.getOrDefault(event.getId(), Map.of());
            int booked = byStatus.getOrDefault(SeatStatus.BOOKED, 0L).intValue();
            int persistedFree = byStatus.getOrDefault(SeatStatus.AVAILABLE, 0L).intValue();
            int held = Math.min(persistedFree, lockManager.activeHoldsForEvent(event.getId()).size());
            int available = persistedFree - held;
            int total = booked + persistedFree;
            int soldPercent = total == 0 ? 0 : (int) Math.round(booked * 100.0 / total);
            int soldTicks = ticks(booked, total);
            int heldTicks = Math.min(EventSummary.STRIP_TICKS - soldTicks, ticks(held, total));
            summaries.add(new EventSummary(event.getId(), event.getName(), event.getArtist(), event.getType(),
                    event.getVenue(), event.getCity(), event.getStartsAt(), event.getDescription(),
                    total, available, held, booked, soldPercent, soldTicks, heldTicks));
        }
        return summaries;
    }

    @Transactional(readOnly = true)
    public Event requireEvent(long eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event", eventId));
    }

    /**
     * Live seat map for one event from the point of view of one browser session.
     * <p>
     * The version is read <em>before</em> the seats, so the snapshot is at least as new as every
     * delta up to that version; a browser re-applies only deltas newer than it.
     *
     * @param holderId the caller's session id; their own holds are flagged {@code mine} so the UI
     *                 can paint them differently from other customers' holds
     */
    @Transactional(readOnly = true)
    public SeatMapView seatMap(long eventId, String holderId) {
        long version = broadcaster.version(eventId);
        Event event = requireEvent(eventId);
        Map<Long, SeatHold> holds = lockManager.activeHoldsForEvent(eventId);
        Instant now = lockManager.now();

        Map<String, List<SeatView>> rows = new LinkedHashMap<>();
        List<SeatView> mine = new ArrayList<>();
        int available = 0;
        int held = 0;
        int booked = 0;
        BigDecimal myTotal = BigDecimal.ZERO;
        long myDeadline = Long.MAX_VALUE;

        for (Seat seat : seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId)) {
            SeatHold hold = holds.get(seat.getId());
            SeatStatus status = publicStatus(seat, hold);
            boolean isMine = status == SeatStatus.HELD && hold.isOwnedBy(holderId);
            long secondsLeft = status == SeatStatus.HELD ? hold.secondsRemaining(now) : 0;

            switch (status) {
                case BOOKED -> booked++;
                case HELD -> held++;
                default -> available++;
            }

            SeatView view = new SeatView(seat.getId(), seat.getLabel(), seat.getRowLabel(),
                    seat.getSeatNumber(), seat.getCategory(), seat.getPrice(), status,
                    isMine, isMine ? secondsLeft : 0);
            rows.computeIfAbsent(seat.getRowLabel(), r -> new ArrayList<>()).add(view);

            if (isMine) {
                mine.add(view);
                myTotal = myTotal.add(seat.getPrice());
                myDeadline = Math.min(myDeadline, secondsLeft);
            }
        }

        mine.sort(Comparator.comparing(SeatView::label));
        long myHoldSeconds = mine.isEmpty() ? 0 : myDeadline;
        return new SeatMapView(eventId, event.getName(), version, rows,
                available, held, booked, available + held + booked, mine, myHoldSeconds, myTotal);
    }

    /**
     * Current public state of just the given seats, plus the event's counters. This is the only
     * work the live-update path does per batch: one indexed lookup and two counts.
     */
    @Transactional(readOnly = true)
    public SeatDelta delta(long eventId, Collection<Long> seatIds) {
        Map<Long, SeatHold> holds = lockManager.activeHoldsForEvent(eventId);
        List<SeatDelta.SeatState> states = seatRepository.findByEventIdAndIdIn(eventId, seatIds).stream()
                .map(seat -> new SeatDelta.SeatState(seat.getId(), publicStatus(seat, holds.get(seat.getId()))))
                .sorted(Comparator.comparingLong(SeatDelta.SeatState::id))
                .toList();

        int total = (int) seatRepository.countByEventId(eventId);
        int booked = (int) seatRepository.countByEventIdAndStatus(eventId, SeatStatus.BOOKED);
        int held = Math.min(total - booked, holds.size());
        return new SeatDelta(0, states, total - booked - held, held, booked);
    }

    /** A sold seat stays sold even if a stale hold still points at it. */
    private static SeatStatus publicStatus(Seat seat, SeatHold hold) {
        if (seat.getStatus() == SeatStatus.BOOKED) {
            return SeatStatus.BOOKED;
        }
        return hold != null ? SeatStatus.HELD : SeatStatus.AVAILABLE;
    }

    private static int ticks(int count, int total) {
        if (total == 0 || count == 0) {
            return 0;
        }
        // Never round a non-zero count down to an invisible zero.
        return Math.max(1, (int) Math.round(count * (double) EventSummary.STRIP_TICKS / total));
    }
}
