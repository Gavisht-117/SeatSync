package com.tiet.ticketing.domain;

import java.math.BigDecimal;

/**
 * Pricing tier of a seat.
 */
public enum SeatCategory {
    VIP("VIP", new BigDecimal("6000")),
    GOLD("Gold", new BigDecimal("3500")),
    SILVER("Silver", new BigDecimal("1500"));

    private final String label;
    private final BigDecimal basePrice;

    SeatCategory(String label, BigDecimal basePrice) {
        this.label = label;
        this.basePrice = basePrice;
    }

    public String getLabel() { return label; }
    public BigDecimal getBasePrice() { return basePrice; }
}
