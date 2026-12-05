package com.tiet.ticketing.bootstrap;

import com.tiet.ticketing.domain.Event;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the submitted database scripts (database/*.sql) against a fresh H2 database in MySQL mode,
 * outside Spring Boot, to show they work on their own and agree with the Java code.
 */
class DatabaseScriptTest {

    private SingleConnectionDataSource dataSource;
    private JdbcTemplate jdbc;

    @BeforeEach
    void createDatabase() {
        dataSource = new SingleConnectionDataSource(
                "jdbc:h2:mem:script-" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE",
                "sa", "", true);
        jdbc = new JdbcTemplate(dataSource);
        run("database/schema.sql", "database/seed.sql");
    }

    @AfterEach
    void dropDatabase() {
        dataSource.destroy();
    }

    @Test
    @DisplayName("seed.sql builds exactly the same seat grids as the application's seeder")
    void seedScriptMatchesJavaSeeder() {
        List<String> expected = new ArrayList<>();
        for (DataSeeder.Listing l : DataSeeder.LINEUP) {
            Event event = new Event(l.name(), l.headliner(), l.type(), l.venue(), l.city(),
                    null, l.description());
            DataSeeder.buildSeatGrid(event, l).forEach(s -> expected.add(String.join("|",
                    l.name(), s.getRowLabel(), String.valueOf(s.getSeatNumber()),
                    s.getCategory().name(), s.getPrice().setScale(2).toPlainString())));
        }

        List<String> actual = jdbc.query("""
                SELECT e.name, s.row_label, s.seat_number, s.category, s.price
                FROM seats s JOIN events e ON e.id = s.event_id
                ORDER BY e.id, s.row_label, s.seat_number""",
                (rs, i) -> String.join("|", rs.getString(1), rs.getString(2),
                        String.valueOf(rs.getInt(3)), rs.getString(4),
                        rs.getBigDecimal(5).setScale(2).toPlainString()));

        assertThat(actual).hasSize(2172).containsExactlyElementsOf(expected);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM events", Integer.class))
                .isEqualTo(DataSeeder.LINEUP.size());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM seats WHERE status <> 'AVAILABLE' OR version <> 0", Integer.class))
                .isZero();
    }

    @Test
    @DisplayName("the schema itself refuses a second ticket for the same seat")
    void uniqueSeatConstraintBlocksDoubleBooking() {
        long seatId = jdbc.queryForObject("SELECT MIN(id) FROM seats", Long.class);
        long bookingA = book("SSAAAAAA");
        long bookingB = book("SSBBBBBB");

        jdbc.update("INSERT INTO tickets (booking_id, seat_id, ticket_code, price) VALUES (?, ?, ?, ?)",
                bookingA, seatId, "TKT-A", new BigDecimal("2500"));

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO tickets (booking_id, seat_id, ticket_code, price) VALUES (?, ?, ?, ?)",
                bookingB, seatId, "TKT-B", new BigDecimal("2500")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_ticket_seat");
    }

    @Test
    @DisplayName("a seat hold can never be written to the database")
    void heldIsNotAPersistedStatus() {
        assertThatThrownBy(() -> jdbc.update("UPDATE seats SET status = 'HELD' WHERE id = 1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_seats_status");
    }

    @Test
    @DisplayName("the reporting queries run, and every integrity check returns no rows")
    void reportingQueriesRun() throws java.io.IOException {
        long seatId = jdbc.queryForObject("SELECT MIN(id) FROM seats", Long.class);
        long booking = book("SSCCCCCC");
        jdbc.update("INSERT INTO tickets (booking_id, seat_id, ticket_code, price) VALUES (?, ?, 'TKT-C', 2500)",
                booking, seatId);
        jdbc.update("UPDATE seats SET status = 'BOOKED', version = version + 1 WHERE id = ?", seatId);
        jdbc.update("""
                INSERT INTO payments (booking_id, amount, status, transaction_ref, card_last4, paid_at)
                VALUES (?, 2500, 'CAPTURED', 'TXN-C', '1486', CURRENT_TIMESTAMP)""", booking);

        String[] statements = new FileSystemResource("database/queries.sql").getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8).split(";");
        List<Integer> integrityRowCounts = new ArrayList<>();
        int index = 0;
        for (String statement : statements) {
            String sql = statement.lines().filter(line -> !line.trim().startsWith("--"))
                    .reduce("", (a, b) -> a + "\n" + b).trim();
            if (sql.isEmpty()) {
                continue;
            }
            index++;
            int rows = jdbc.queryForList(sql).size();
            if (index >= 5) {               // queries 5 to 8 are the integrity checks
                integrityRowCounts.add(rows);
            }
        }

        assertThat(index).isEqualTo(8);
        assertThat(integrityRowCounts).containsOnly(0);
    }

    private long book(String ref) {
        jdbc.update("""
                INSERT INTO bookings (booking_ref, event_id, customer_name, customer_email,
                                      total_amount, status, created_at)
                VALUES (?, 1, 'Test', 'test@example.com', 2500, 'CONFIRMED', CURRENT_TIMESTAMP)""", ref);
        return jdbc.queryForObject("SELECT id FROM bookings WHERE booking_ref = ?", Long.class, ref);
    }

    private void run(String... scripts) {
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        for (String script : scripts) {
            populator.addScript(new FileSystemResource(script));
        }
        populator.execute(dataSource);
    }
}
