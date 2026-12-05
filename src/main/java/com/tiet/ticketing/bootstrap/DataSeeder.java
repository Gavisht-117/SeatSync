package com.tiet.ticketing.bootstrap;

import com.tiet.ticketing.domain.Event;
import com.tiet.ticketing.domain.EventType;
import com.tiet.ticketing.domain.Seat;
import com.tiet.ticketing.domain.SeatCategory;
import com.tiet.ticketing.repository.EventRepository;
import com.tiet.ticketing.repository.SeatRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds a demo line-up on first start. It runs only when the database is empty, so restarting the
 * application keeps existing bookings; the line-up does not change between refreshes.
 * <p>
 * The events are deliberately varied, from a 72-seat chef's table to a 704-seat stadium show, so
 * the engine, the seat map and the pricing are exercised at very different scales. These are demo
 * listings for a college project, not real ticket sales.
 */
@Configuration
public class DataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    /**
     * One event and the shape of its venue.
     *
     * @param vipRows  rows at the front sold as VIP
     * @param goldRows rows after those sold as Gold; the rest are Silver
     */
    record Listing(String name, String headliner, EventType type, String venue, String city,
                   int daysAhead, LocalTime doors, String description,
                   int rows, int seatsPerRow, int vipRows, int goldRows,
                   int vipPrice, int goldPrice, int silverPrice) {
    }

    static final List<Listing> LINEUP = List.of(
            new Listing("Mumbai Street Food Festival: Chef's Table", "Twelve kitchens, one long table",
                    EventType.FOOD, "Mahalaxmi Racecourse Pavilion", "Mumbai", 7, LocalTime.of(19, 0),
                    "A seated tasting menu: twelve courses from twelve of the city's best street-food stalls.",
                    6, 12, 1, 2, 2500, 1800, 1200),
            new Listing("Ado Live in Mumbai", "Ado", EventType.CONCERT,
                    "NSCI Dome", "Mumbai", 12, LocalTime.of(19, 30),
                    "The Japanese singer's first show in India. The front rows will be gone in seconds.",
                    18, 28, 3, 6, 9500, 5500, 2800),
            new Listing("Prateek Kuhad: Unplugged", "Prateek Kuhad", EventType.CONCERT,
                    "Kamani Auditorium", "New Delhi", 15, LocalTime.of(20, 0),
                    "An intimate acoustic set, just a guitar, a piano and a quiet room.",
                    8, 14, 2, 3, 4500, 2999, 1499),
            new Listing("Mumbai Comic Con: Main Stage", "Comic Con India", EventType.CONVENTION,
                    "Jio World Convention Centre", "Mumbai", 18, LocalTime.of(11, 0),
                    "Reserved seats for the main-stage panels, premieres and celebrity Q&As.",
                    14, 24, 2, 5, 3999, 1999, 999),
            new Listing("India Cosplay Championship: Grand Finals", "Comic Con India", EventType.CONVENTION,
                    "Bangalore International Exhibition Centre", "Bengaluru", 25, LocalTime.of(15, 0),
                    "Forty finalists, one stage, and the national title on the line.",
                    10, 18, 2, 3, 1499, 899, 499),
            new Listing("Zakir Khan: Live", "Zakir Khan", EventType.COMEDY,
                    "Siri Fort Auditorium", "New Delhi", 30, LocalTime.of(20, 30),
                    "Two hours of new material. Phones stay in pockets.",
                    12, 22, 2, 4, 3000, 1800, 999),
            new Listing("Arijit Singh: Live in Concert", "Arijit Singh", EventType.CONCERT,
                    "Jawaharlal Nehru Stadium", "New Delhi", 40, LocalTime.of(19, 0),
                    "The biggest show of the season: 22 rows of seating in front of the stage.",
                    22, 32, 3, 7, 12000, 6000, 2500));

    @Bean
    ApplicationRunner seedData(EventRepository events, SeatRepository seats) {
        return args -> seed(events, seats);
    }

    /**
     * Not annotated {@code @Transactional}: it is called from inside this class, where Spring's
     * proxy would not apply, so the annotation would only pretend. Each repository call runs in
     * its own transaction, and seeding is idempotent because it only runs on an empty database.
     */
    void seed(EventRepository events, SeatRepository seats) {
        if (events.count() > 0) {
            log.info("Database already seeded: {} event(s), {} seat(s)", events.count(), seats.count());
            return;
        }

        LocalDate today = LocalDate.now();
        for (Listing l : LINEUP) {
            Event event = events.save(new Event(l.name(), l.headliner(), l.type(), l.venue(), l.city(),
                    LocalDateTime.of(today.plusDays(l.daysAhead()), l.doors()), l.description()));
            seats.saveAll(buildSeatGrid(event, l));
        }
        log.info("Seeded {} events and {} seats", LINEUP.size(), seats.count());
    }

    /** Rows A, B, C, ...: VIP at the front, then Gold, then Silver to the back. */
    static List<Seat> buildSeatGrid(Event event, Listing l) {
        List<Seat> grid = new ArrayList<>();
        for (int r = 0; r < l.rows(); r++) {
            String row = rowLabel(r);
            SeatCategory category = r < l.vipRows() ? SeatCategory.VIP
                    : r < l.vipRows() + l.goldRows() ? SeatCategory.GOLD
                    : SeatCategory.SILVER;
            int price = switch (category) {
                case VIP -> l.vipPrice();
                case GOLD -> l.goldPrice();
                case SILVER -> l.silverPrice();
            };
            for (int n = 1; n <= l.seatsPerRow(); n++) {
                grid.add(new Seat(event, row, n, category, BigDecimal.valueOf(price)));
            }
        }
        return grid;
    }

    /**
     * Rows are lettered A to Z. Seat queries order rows alphabetically, so a 27th row ("AA")
     * would sort before "B"; venues are therefore capped at 26 rows.
     */
    static String rowLabel(int index) {
        if (index >= 26) {
            throw new IllegalArgumentException("Venues are limited to 26 lettered rows");
        }
        return String.valueOf((char) ('A' + index));
    }
}
