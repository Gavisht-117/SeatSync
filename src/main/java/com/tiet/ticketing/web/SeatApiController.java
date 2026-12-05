package com.tiet.ticketing.web;

import com.tiet.ticketing.dto.BookingView;
import com.tiet.ticketing.dto.CheckoutRequest;
import com.tiet.ticketing.dto.EventSummary;
import com.tiet.ticketing.dto.HoldRequest;
import com.tiet.ticketing.dto.HoldResponse;
import com.tiet.ticketing.dto.SeatMapView;
import com.tiet.ticketing.service.BookingService;
import com.tiet.ticketing.service.ReservationService;
import com.tiet.ticketing.service.SeatMapBroadcaster;
import com.tiet.ticketing.service.SeatMapService;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * JSON API consumed by the seat-map page.
 */
@RestController
@RequestMapping("/api")
public class SeatApiController {

    private final SeatMapService seatMapService;
    private final ReservationService reservationService;
    private final BookingService bookingService;
    private final SeatMapBroadcaster broadcaster;
    private final HolderIdResolver holderIds;

    public SeatApiController(SeatMapService seatMapService, ReservationService reservationService,
                             BookingService bookingService, SeatMapBroadcaster broadcaster,
                             HolderIdResolver holderIds) {
        this.seatMapService = seatMapService;
        this.reservationService = reservationService;
        this.bookingService = bookingService;
        this.broadcaster = broadcaster;
        this.holderIds = holderIds;
    }

    /**
     * Starts (or resumes) a session and hands back the CSRF token that every write must echo in
     * a header. Browsers read the token from a meta tag instead; this endpoint exists for API
     * clients such as the load-test script. Other origins cannot read the response, so exposing
     * the token here does not weaken it.
     */
    @GetMapping("/session")
    public Map<String, String> session(HttpSession session, CsrfToken csrf) {
        return Map.of("holderId", holderIds.resolve(session),
                "csrfHeader", csrf.getHeaderName(),
                "csrfToken", csrf.getToken());
    }

    @GetMapping("/events")
    public List<EventSummary> events() {
        return seatMapService.listEvents();
    }

    @GetMapping("/events/{eventId}/seats")
    public SeatMapView seatMap(@PathVariable long eventId, HttpSession session) {
        return seatMapService.seatMap(eventId, holderIds.resolve(session));
    }

    /** Live seat changes, pushed as coalesced deltas (Server-Sent Events). */
    @GetMapping(value = "/events/{eventId}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable long eventId) {
        seatMapService.requireEvent(eventId);
        return broadcaster.subscribe(eventId);
    }

    @PostMapping("/events/{eventId}/holds")
    public HoldResponse hold(@PathVariable long eventId, @Valid @RequestBody HoldRequest request,
                             HttpSession session) {
        return reservationService.hold(eventId, request, holderIds.resolve(session));
    }

    @GetMapping("/events/{eventId}/holds")
    public HoldResponse currentHold(@PathVariable long eventId, HttpSession session) {
        return reservationService.currentHold(eventId, holderIds.resolve(session));
    }

    @DeleteMapping("/events/{eventId}/holds/{seatId}")
    public HoldResponse releaseSeat(@PathVariable long eventId, @PathVariable long seatId,
                                    HttpSession session) {
        return reservationService.releaseSeat(eventId, seatId, holderIds.resolve(session));
    }

    @DeleteMapping("/events/{eventId}/holds")
    public HoldResponse abandon(@PathVariable long eventId, HttpSession session) {
        return reservationService.abandon(eventId, holderIds.resolve(session));
    }

    @PostMapping("/events/{eventId}/checkout")
    public Map<String, String> checkout(@PathVariable long eventId,
                                        @Valid @RequestBody CheckoutRequest request,
                                        HttpSession session) {
        String ref = reservationService.checkout(eventId, request, holderIds.resolve(session));
        return Map.of("bookingRef", ref, "redirect", "/bookings/" + ref);
    }

    @GetMapping("/bookings/{ref}")
    public BookingView booking(@PathVariable String ref) {
        return bookingService.findByRef(ref);
    }
}
