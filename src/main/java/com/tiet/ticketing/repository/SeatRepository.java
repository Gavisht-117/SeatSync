package com.tiet.ticketing.repository;

import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(Long eventId);

    List<Seat> findByEventIdAndIdIn(Long eventId, Collection<Long> ids);

    long countByEventIdAndStatus(Long eventId, SeatStatus status);

    long countByEventId(Long eventId);

    long countByStatus(SeatStatus status);

    @Query("select s.event.id, s.status, count(s) from Seat s group by s.event.id, s.status")
    List<Object[]> countGroupedByEventAndStatus();

    @Query("select count(t) from Ticket t where t.seat.id = :seatId")
    long countTicketsForSeat(@Param("seatId") Long seatId);
}
