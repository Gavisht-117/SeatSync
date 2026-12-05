package com.tiet.ticketing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Externalised configuration for the reservation engine (prefix {@code ticketing}).
 */
@ConfigurationProperties(prefix = "ticketing")
public class TicketingProperties {

    /** Lifetime of an in-memory seat hold. */
    private Duration holdTtl = Duration.ofMinutes(10);
    /** Interval between sweeps that release expired holds. */
    private Duration sweepInterval = Duration.ofSeconds(5);
    /** Interval at which pending seat changes are pushed to browsers as one delta. */
    private Duration broadcastInterval = Duration.ofMillis(200);
    /** Maximum number of seats a single customer may hold per event. */
    private int maxSeatsPerHolder = 6;
    /** Simulated latency of the payment gateway. */
    private Duration paymentLatency = Duration.ofMillis(400);
    private final RateLimit rateLimit = new RateLimit();
    private final Admin admin = new Admin();

    public static class RateLimit {
        private int capacity = 40;
        private int refillPerSecond = 20;

        public int getCapacity() { return capacity; }
        public void setCapacity(int capacity) { this.capacity = capacity; }
        public int getRefillPerSecond() { return refillPerSecond; }
        public void setRefillPerSecond(int refillPerSecond) { this.refillPerSecond = refillPerSecond; }
    }

    /** Back-office account. Leave the password empty to have a random one generated at start-up. */
    public static class Admin {
        private String username = "boxoffice";
        private String password = "";

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
    }

    public Duration getHoldTtl() { return holdTtl; }
    public void setHoldTtl(Duration holdTtl) { this.holdTtl = holdTtl; }
    public Duration getSweepInterval() { return sweepInterval; }
    public void setSweepInterval(Duration sweepInterval) { this.sweepInterval = sweepInterval; }
    public Duration getBroadcastInterval() { return broadcastInterval; }
    public void setBroadcastInterval(Duration broadcastInterval) { this.broadcastInterval = broadcastInterval; }
    public int getMaxSeatsPerHolder() { return maxSeatsPerHolder; }
    public void setMaxSeatsPerHolder(int maxSeatsPerHolder) { this.maxSeatsPerHolder = maxSeatsPerHolder; }
    public Duration getPaymentLatency() { return paymentLatency; }
    public void setPaymentLatency(Duration paymentLatency) { this.paymentLatency = paymentLatency; }
    public RateLimit getRateLimit() { return rateLimit; }
    public Admin getAdmin() { return admin; }
}
