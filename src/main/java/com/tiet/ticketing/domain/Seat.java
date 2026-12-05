package com.tiet.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.math.BigDecimal;

/**
 * A physical seat for an event. The {@code version} column gives JPA optimistic locking, which is
 * the second line of defence against double booking (after the in-memory hold).
 */
@Entity
@Table(name = "seats",
        uniqueConstraints = @UniqueConstraint(name = "uk_seat_position",
                columnNames = {"event_id", "row_label", "seat_number"}),
        indexes = @Index(name = "idx_seat_event", columnList = "event_id"))
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    private Event event;

    @Column(name = "row_label", nullable = false, length = 3)
    private String rowLabel;

    @Column(name = "seat_number", nullable = false)
    private int seatNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SeatCategory category;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private SeatStatus status = SeatStatus.AVAILABLE;

    @Version
    private long version;

    protected Seat() {
    }

    /** A seat priced at its tier's default price. */
    public Seat(Event event, String rowLabel, int seatNumber, SeatCategory category) {
        this(event, rowLabel, seatNumber, category, category.getBasePrice());
    }

    /** A seat with an event-specific price: a VIP seat at a stadium concert costs more than one at a food tasting. */
    public Seat(Event event, String rowLabel, int seatNumber, SeatCategory category, BigDecimal price) {
        this.event = event;
        this.rowLabel = rowLabel;
        this.seatNumber = seatNumber;
        this.category = category;
        this.price = price;
    }

    /**
     * Marks the seat as sold. Called only inside the checkout transaction.
     *
     * @throws IllegalStateException if the seat was already sold
     */
    public void markBooked() {
        if (status == SeatStatus.BOOKED) {
            throw new IllegalStateException("Seat " + getLabel() + " is already booked");
        }
        status = SeatStatus.BOOKED;
    }

    public String getLabel() {
        return rowLabel + seatNumber;
    }

    public Long getId() { return id; }
    public Event getEvent() { return event; }
    public String getRowLabel() { return rowLabel; }
    public int getSeatNumber() { return seatNumber; }
    public SeatCategory getCategory() { return category; }
    public BigDecimal getPrice() { return price; }
    public SeatStatus getStatus() { return status; }
    public long getVersion() { return version; }
}
