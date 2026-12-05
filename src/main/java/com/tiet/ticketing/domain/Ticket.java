package com.tiet.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;

/**
 * One admitted seat inside a booking. The UNIQUE constraint on {@code seat_id} is the final,
 * database-level guarantee that a seat can never be sold twice.
 */
@Entity
@Table(name = "tickets",
        uniqueConstraints = @UniqueConstraint(name = "uk_ticket_seat", columnNames = "seat_id"))
public class Ticket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booking_id", nullable = false)
    private Booking booking;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seat_id", nullable = false)
    private Seat seat;

    @Column(name = "ticket_code", nullable = false, unique = true, length = 24)
    private String ticketCode;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    protected Ticket() {
    }

    public Ticket(Booking booking, Seat seat, String ticketCode) {
        this.booking = booking;
        this.seat = seat;
        this.ticketCode = ticketCode;
        this.price = seat.getPrice();
    }

    public Long getId() { return id; }
    public Booking getBooking() { return booking; }
    public Seat getSeat() { return seat; }
    public String getTicketCode() { return ticketCode; }
    public BigDecimal getPrice() { return price; }
}
