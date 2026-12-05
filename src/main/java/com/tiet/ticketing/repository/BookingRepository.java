package com.tiet.ticketing.repository;

import com.tiet.ticketing.domain.Booking;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query("select distinct b from Booking b join fetch b.event left join fetch b.tickets t "
            + "left join fetch t.seat where b.bookingRef = :ref")
    Optional<Booking> findDetailedByRef(String ref);

    /**
     * Fetches only the event eagerly. Fetch-joining the tickets collection here would make
     * Hibernate apply the "top 10" in memory after loading every booking in the table; the
     * tickets of ten bookings are instead loaded lazily inside the read-only transaction.
     */
    @EntityGraph(attributePaths = {"event"})
    List<Booking> findTop10ByOrderByCreatedAtDesc();

    @Query("select coalesce(sum(b.totalAmount), 0) from Booking b where b.status = 'CONFIRMED'")
    BigDecimal totalRevenue();

    boolean existsByBookingRef(String bookingRef);
}
