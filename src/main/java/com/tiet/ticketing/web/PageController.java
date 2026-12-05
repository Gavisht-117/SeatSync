package com.tiet.ticketing.web;

import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.domain.Event;
import com.tiet.ticketing.domain.EventType;
import com.tiet.ticketing.dto.EventSummary;
import com.tiet.ticketing.exception.TicketingException;
import com.tiet.ticketing.lock.SeatLockManager;
import com.tiet.ticketing.service.BookingService;
import com.tiet.ticketing.service.HoldSweeper;
import com.tiet.ticketing.service.ReservationService;
import com.tiet.ticketing.service.SeatMapBroadcaster;
import com.tiet.ticketing.service.SeatMapService;
import com.tiet.ticketing.service.SeatUpdatePublisher;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Server-rendered pages (Thymeleaf).
 */
@Controller
public class PageController {

    private final SeatMapService seatMapService;
    private final BookingService bookingService;
    private final ReservationService reservationService;
    private final SeatLockManager lockManager;
    private final SeatMapBroadcaster broadcaster;
    private final SeatUpdatePublisher publisher;
    private final HoldSweeper sweeper;
    private final TicketingProperties props;
    private final HolderIdResolver holderIds;

    public PageController(SeatMapService seatMapService, BookingService bookingService,
                          ReservationService reservationService, SeatLockManager lockManager,
                          SeatMapBroadcaster broadcaster, SeatUpdatePublisher publisher,
                          HoldSweeper sweeper, TicketingProperties props, HolderIdResolver holderIds) {
        this.seatMapService = seatMapService;
        this.bookingService = bookingService;
        this.reservationService = reservationService;
        this.lockManager = lockManager;
        this.broadcaster = broadcaster;
        this.publisher = publisher;
        this.sweeper = sweeper;
        this.props = props;
        this.holderIds = holderIds;
    }

    /** The live line-up drives both the ticker on every page and the listing on the home page. */
    @ModelAttribute("lineup")
    public List<EventSummary> lineup() {
        return seatMapService.listEvents();
    }

    /**
     * The line-up, optionally filtered to one kind of event. The ticker keeps showing everything.
     */
    @GetMapping("/")
    public String home(@RequestParam(name = "type", required = false) EventType type,
                       @ModelAttribute("lineup") List<EventSummary> lineup, Model model) {
        Map<EventType, Long> counts = new EnumMap<>(EventType.class);
        for (EventType t : EventType.values()) {
            counts.put(t, lineup.stream().filter(e -> e.type() == t).count());
        }
        model.addAttribute("shows", type == null ? lineup
                : lineup.stream().filter(e -> e.type() == type).toList());
        model.addAttribute("activeType", type);
        model.addAttribute("typeCounts", counts);
        return "index";
    }

    @GetMapping("/events/{eventId}")
    public String seatMap(@PathVariable long eventId, Model model, HttpSession session) {
        Event event = seatMapService.requireEvent(eventId);
        model.addAttribute("event", event);
        model.addAttribute("holderId", holderIds.resolve(session));
        model.addAttribute("holdMinutes", props.getHoldTtl().toMinutes());
        model.addAttribute("maxSeats", props.getMaxSeatsPerHolder());
        return "seatmap";
    }

    @GetMapping("/bookings/{ref}")
    public String booking(@PathVariable String ref, Model model) {
        model.addAttribute("booking", bookingService.findByRef(ref));
        return "booking";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/admin")
    public String admin(Model model, HttpServletResponse response) {
        // Self-refresh via a response header: no inline script or meta tag, so the CSP stays strict.
        response.setHeader("Refresh", "5");
        model.addAttribute("bookings", bookingService.recentBookings());
        model.addAttribute("activeHolds", lockManager.allActiveHolds());
        model.addAttribute("liveListeners", broadcaster.listenerCount());
        model.addAttribute("expiredReleased", sweeper.getTotalReleased());
        model.addAttribute("refundsIssued", reservationService.getRefundsIssued());
        model.addAttribute("deltasPublished", publisher.getDeltasPublished());
        model.addAttribute("holdTtl", props.getHoldTtl().toSeconds());
        model.addAttribute("now", lockManager.now());
        return "admin";
    }

    /** Renders business failures (unknown booking reference, bad event id) as a friendly page. */
    @ExceptionHandler(TicketingException.class)
    public String handleBusiness(TicketingException e, Model model, HttpServletResponse response) {
        response.setStatus(e.getStatus().value());
        model.addAttribute("lineup", seatMapService.listEvents());
        model.addAttribute("status", e.getStatus().value());
        model.addAttribute("code", e.getCode());
        model.addAttribute("message", e.getMessage());
        return "error-page";
    }
}
