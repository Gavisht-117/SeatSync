package com.tiet.ticketing.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tiet.ticketing.dto.HoldRequest;
import com.tiet.ticketing.repository.EventRepository;
import com.tiet.ticketing.repository.SeatRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer tests: status codes, error bodies, validation, security and page rendering.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:webtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "ticketing.payment-latency=5ms",
        "ticketing.admin.password=test-only"
})
class SeatApiControllerTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EventRepository eventRepository;
    @Autowired SeatRepository seatRepository;

    private long eventId;

    @BeforeEach
    void setUp() {
        eventId = eventRepository.findAllByOrderByStartsAtAsc().get(0).getId();
    }

    // ------------------------------------------------------------------ API behaviour

    @Test
    @DisplayName("the seat map is returned with per-row seats and counters")
    void seatMapIsServed() throws Exception {
        mvc.perform(get("/api/events/{id}/seats", eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value(eventId))
                .andExpect(jsonPath("$.total").value((int) seatRepository.countByEventId(eventId)))
                .andExpect(jsonPath("$.rows.A").isArray())
                .andExpect(jsonPath("$.rows.A[0].category").value("VIP"));
    }

    @Test
    @DisplayName("an unknown event returns 404 with a NOT_FOUND code")
    void unknownEventIs404() throws Exception {
        mvc.perform(get("/api/events/{id}/seats", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("an empty seat selection fails validation")
    void emptySelectionIsRejected() throws Exception {
        mvc.perform(post("/api/events/{id}/holds", eventId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new HoldRequest(List.of()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("a seat id from another event cannot be held")
    void seatFromAnotherEventIsRejected() throws Exception {
        long otherEventId = eventRepository.findAllByOrderByStartsAtAsc().get(1).getId();
        long foreignSeatId = seatRepository
                .findByEventIdOrderByRowLabelAscSeatNumberAsc(otherEventId).get(0).getId();

        mvc.perform(post("/api/events/{id}/holds", eventId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new HoldRequest(List.of(foreignSeatId)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("checkout with an invalid card shape fails validation, not the gateway")
    void malformedCardIsRejected() throws Exception {
        String body = """
                {"customerName":"A","customerEmail":"a@example.com","cardNumber":"12","cvv":"1"}""";
        mvc.perform(post("/api/events/{id}/checkout", eventId).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("an unknown booking reference returns 404")
    void unknownBookingIs404() throws Exception {
        mvc.perform(get("/api/bookings/{ref}", "SSZZZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ------------------------------------------------------------------ security

    @Test
    @DisplayName("a write without a CSRF token is refused with a JSON error")
    void writeWithoutCsrfIsForbidden() throws Exception {
        long seatId = seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId).get(0).getId();
        mvc.perform(post("/api/events/{id}/holds", eventId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new HoldRequest(List.of(seatId)))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
    }

    @Test
    @DisplayName("the session endpoint hands API clients a CSRF token")
    void sessionEndpointIssuesToken() throws Exception {
        mvc.perform(get("/api/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.csrfHeader").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andExpect(jsonPath("$.holderId").value(org.hamcrest.Matchers.startsWith("H-")));
    }

    @Test
    @DisplayName("the back office redirects anonymous visitors to the sign-in page")
    void backOfficeRequiresLogin() throws Exception {
        mvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("an administrator can open the back office")
    void adminCanOpenBackOffice() throws Exception {
        mvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Back office")));
    }

    @Test
    @DisplayName("pages carry a strict Content-Security-Policy and refuse framing")
    void securityHeadersArePresent() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    // ------------------------------------------------------------------ pages render

    @Test
    @DisplayName("the line-up page renders every seeded event")
    void homePageRenders() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ado Live in Mumbai")))
                .andExpect(content().string(containsString("Mumbai Comic Con: Main Stage")))
                .andExpect(content().string(containsString("Zakir Khan: Live")));
    }

    @Test
    @DisplayName("the line-up can be filtered to one kind of event")
    void lineUpFiltersByType() throws Exception {
        String all = mvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String food = mvc.perform(get("/").param("type", "FOOD")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // Other events still scroll past in the ticker, so count listing entries, not names.
        assertThat(countOf(all, "<li class=\"show\">")).isEqualTo(eventRepository.count());
        assertThat(countOf(food, "<li class=\"show\">")).isEqualTo(1);
        assertThat(food).contains("Chef&#39;s Table");
    }

    private static long countOf(String haystack, String needle) {
        return (haystack.length() - haystack.replace(needle, "").length()) / needle.length();
    }

    @Test
    @DisplayName("the seat-map page renders and exposes the CSRF token to its script")
    void seatMapPageRenders() throws Exception {
        mvc.perform(get("/events/{id}", eventId))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("/js/seatmap.js")));
    }

    @Test
    @DisplayName("an unknown booking page renders the friendly error page with a 404")
    void unknownBookingPageIs404() throws Exception {
        mvc.perform(get("/bookings/{ref}", "SSZZZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("NOT_FOUND")));
    }
}
