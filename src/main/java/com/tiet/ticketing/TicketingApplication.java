package com.tiet.ticketing;

import com.tiet.ticketing.config.TicketingProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of SeatSync, a high-concurrency event ticketing engine.
 */
@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(TicketingProperties.class)
public class TicketingApplication {

    public static void main(String[] args) {
        SpringApplication.run(TicketingApplication.class, args);
    }
}
