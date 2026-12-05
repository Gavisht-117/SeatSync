package com.tiet.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * A ticketed event: a concert, a convention, a comedy show or a food event.
 */
@Entity
@Table(name = "events")
public class Event {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    /** Headliner, organiser or host shown above the title. */
    @Column(nullable = false, length = 120)
    private String artist;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private EventType type;

    @Column(nullable = false, length = 120)
    private String venue;

    @Column(nullable = false, length = 60)
    private String city;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(length = 500)
    private String description;

    protected Event() {
    }

    public Event(String name, String artist, EventType type, String venue, String city,
                 LocalDateTime startsAt, String description) {
        this.name = name;
        this.artist = artist;
        this.type = type;
        this.venue = venue;
        this.city = city;
        this.startsAt = startsAt;
        this.description = description;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getArtist() { return artist; }
    public EventType getType() { return type; }
    public String getVenue() { return venue; }
    public String getCity() { return city; }
    public LocalDateTime getStartsAt() { return startsAt; }
    public String getDescription() { return description; }
}
