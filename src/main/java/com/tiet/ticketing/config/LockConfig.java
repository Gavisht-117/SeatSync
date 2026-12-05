package com.tiet.ticketing.config;

import com.tiet.ticketing.lock.SeatLockManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wires the plain-Java lock manager into the Spring container as a singleton, so every request
 * thread shares one lock table.
 */
@Configuration
public class LockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }

    @Bean
    public SeatLockManager seatLockManager(Clock clock, TicketingProperties props) {
        return new SeatLockManager(clock, props.getHoldTtl(), props.getMaxSeatsPerHolder());
    }
}
