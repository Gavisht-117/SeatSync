package com.tiet.ticketing.domain;

/**
 * Kind of event, used to label and filter the line-up.
 */
public enum EventType {
    CONCERT("Concert"),
    CONVENTION("Convention"),
    COMEDY("Comedy"),
    FOOD("Food & drink");

    private final String label;

    EventType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
