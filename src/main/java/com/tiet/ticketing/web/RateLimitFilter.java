package com.tiet.ticketing.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tiet.ticketing.config.TicketingProperties;
import com.tiet.ticketing.dto.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Per-IP token-bucket rate limiter on the API and on the booking pages. During a ticket drop the
 * engine is defended not only by locks but by refusing abusive request rates at the edge, which
 * keeps the thread pool available for genuine customers. Covering {@code /bookings/} as well
 * stops anyone from enumerating booking references at full speed.
 * <p>
 * It runs before Spring Security, so a flood is shed before any session or CSRF work is done.
 */
@Component
@Order(SecurityProperties.DEFAULT_FILTER_ORDER - 10)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long IDLE_EVICTION_NANOS = TimeUnit.MINUTES.toNanos(10);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final TicketingProperties props;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(TicketingProperties props, ObjectMapper objectMapper) {
        this.props = props;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        boolean limited = uri.startsWith("/api/") || uri.startsWith("/bookings/");
        // Live seat-map streams are long-lived; they must not consume the request budget.
        return !limited || uri.endsWith("/stream");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String key = request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
        Bucket bucket = buckets.computeIfAbsent(key, k -> new Bucket(
                props.getRateLimit().getCapacity(), props.getRateLimit().getRefillPerSecond()));

        if (!bucket.tryConsume()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader("Retry-After", "1");
            objectMapper.writeValue(response.getWriter(), ApiError.of("RATE_LIMITED",
                    "Too many requests. The box office is busy, please retry in a moment."));
            return;
        }
        chain.doFilter(request, response);
    }

    /** Forgets clients that have been quiet for ten minutes, so the table cannot grow forever. */
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void evictIdleBuckets() {
        long now = System.nanoTime();
        buckets.values().removeIf(bucket -> bucket.idleFor(now) > IDLE_EVICTION_NANOS);
    }

    int trackedClients() {
        return buckets.size();
    }

    /** Classic token bucket: {@code capacity} burst, refilled at {@code refillPerSecond}. */
    private static final class Bucket {
        private final double capacity;
        private final double refillPerSecond;
        private double tokens;
        private long lastRefillNanos;

        Bucket(int capacity, int refillPerSecond) {
            this.capacity = capacity;
            this.refillPerSecond = refillPerSecond;
            this.tokens = capacity;
            this.lastRefillNanos = System.nanoTime();
        }

        synchronized boolean tryConsume() {
            long now = System.nanoTime();
            double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000.0;
            lastRefillNanos = now;
            tokens = Math.min(capacity, tokens + elapsedSeconds * refillPerSecond);
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return true;
            }
            return false;
        }

        synchronized long idleFor(long now) {
            return now - lastRefillNanos;
        }
    }
}
