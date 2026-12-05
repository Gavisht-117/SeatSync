-- =============================================================================
-- SeatSync: database schema
-- UCS553 Enterprise Web Application project
--
-- Target: MySQL 8.0+. The application runs the same script on embedded H2 in
-- MySQL-compatibility mode, then Hibernate validates every table and column
-- against the JPA entities (spring.jpa.hibernate.ddl-auto=validate), so this file
-- and the Java domain model cannot drift apart.
--
-- Safe to run more than once: every table is created only if it is missing.
--
-- Committed state only. The 10-minute seat hold lives in the application's
-- in-memory lock table and is never written here, which is why seats.status has
-- no HELD value and an abandoned checkout costs zero database writes.
-- =============================================================================

CREATE TABLE IF NOT EXISTS events (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    name         VARCHAR(120) NOT NULL,
    artist       VARCHAR(120) NOT NULL,
    type         VARCHAR(16)  NOT NULL,
    venue        VARCHAR(120) NOT NULL,
    city         VARCHAR(60)  NOT NULL,
    starts_at    DATETIME(6)  NOT NULL,
    description  VARCHAR(500),
    CONSTRAINT pk_events      PRIMARY KEY (id),
    CONSTRAINT ck_events_type CHECK (type IN ('CONCERT', 'CONVENTION', 'COMEDY', 'FOOD'))
);

-- One row per physical seat. version drives JPA optimistic locking: a commit that
-- read an older version fails instead of overwriting a newer one.
CREATE TABLE IF NOT EXISTS seats (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    event_id     BIGINT        NOT NULL,
    row_label    VARCHAR(3)    NOT NULL,
    seat_number  INT           NOT NULL,
    category     VARCHAR(10)   NOT NULL,
    price        DECIMAL(10,2) NOT NULL,
    status       VARCHAR(10)   NOT NULL DEFAULT 'AVAILABLE',
    version      BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_seats          PRIMARY KEY (id),
    CONSTRAINT fk_seats_event    FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT uk_seat_position  UNIQUE (event_id, row_label, seat_number),
    CONSTRAINT ck_seats_category CHECK (category IN ('VIP', 'GOLD', 'SILVER')),
    CONSTRAINT ck_seats_status   CHECK (status IN ('AVAILABLE', 'BOOKED')),
    CONSTRAINT ck_seats_number   CHECK (seat_number > 0),
    CONSTRAINT ck_seats_price    CHECK (price >= 0)
);

CREATE TABLE IF NOT EXISTS bookings (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    booking_ref     VARCHAR(16)   NOT NULL,
    event_id        BIGINT        NOT NULL,
    customer_name   VARCHAR(80)   NOT NULL,
    customer_email  VARCHAR(120)  NOT NULL,
    total_amount    DECIMAL(12,2) NOT NULL,
    status          VARCHAR(12)   NOT NULL,
    created_at      DATETIME(6)   NOT NULL,
    CONSTRAINT pk_bookings        PRIMARY KEY (id),
    CONSTRAINT fk_bookings_event  FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT uk_booking_ref     UNIQUE (booking_ref),
    CONSTRAINT ck_bookings_status CHECK (status IN ('CONFIRMED', 'CANCELLED')),
    CONSTRAINT ck_bookings_total  CHECK (total_amount >= 0)
);

-- UNIQUE (seat_id) is the last line of defence against double booking: even if
-- every application-level check were bypassed, the database refuses a second
-- ticket for the same seat.
CREATE TABLE IF NOT EXISTS tickets (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id   BIGINT        NOT NULL,
    seat_id      BIGINT        NOT NULL,
    ticket_code  VARCHAR(24)   NOT NULL,
    price        DECIMAL(10,2) NOT NULL,
    CONSTRAINT pk_tickets         PRIMARY KEY (id),
    CONSTRAINT fk_tickets_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_tickets_seat    FOREIGN KEY (seat_id)    REFERENCES seats (id),
    CONSTRAINT uk_ticket_seat     UNIQUE (seat_id),
    CONSTRAINT uk_ticket_code     UNIQUE (ticket_code)
);

-- One payment per booking. Only the last four card digits are ever stored.
CREATE TABLE IF NOT EXISTS payments (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    booking_id       BIGINT        NOT NULL,
    amount           DECIMAL(12,2) NOT NULL,
    status           VARCHAR(12)   NOT NULL,
    transaction_ref  VARCHAR(40)   NOT NULL,
    card_last4       CHAR(4)       NOT NULL,
    paid_at          DATETIME(6)   NOT NULL,
    CONSTRAINT pk_payments         PRIMARY KEY (id),
    CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT uk_payment_booking  UNIQUE (booking_id),
    CONSTRAINT uk_payment_txn      UNIQUE (transaction_ref),
    CONSTRAINT ck_payments_status  CHECK (status IN ('CAPTURED', 'REFUNDED'))
);
