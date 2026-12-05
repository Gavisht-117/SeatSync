-- =============================================================================
-- SeatSync: reporting and integrity queries
-- Read-only. Run against a database built from schema.sql (and seed.sql or the
-- running application). Target: MySQL 8.0+, and it also runs on H2 in MySQL mode.
-- =============================================================================

-- 1. Sales per event: seats sold, seats left, and percentage sold.
SELECT e.id,
       e.name,
       COUNT(s.id)                                              AS total_seats,
       SUM(CASE WHEN s.status = 'BOOKED' THEN 1 ELSE 0 END)     AS booked,
       SUM(CASE WHEN s.status = 'AVAILABLE' THEN 1 ELSE 0 END)  AS available,
       ROUND(100.0 * SUM(CASE WHEN s.status = 'BOOKED' THEN 1 ELSE 0 END) / COUNT(s.id), 1)
                                                                AS percent_sold
FROM events e
JOIN seats s ON s.event_id = e.id
GROUP BY e.id, e.name
ORDER BY e.id;

-- 2. Revenue per event from captured payments (refunded payments are excluded).
SELECT e.name,
       COUNT(b.id)               AS bookings,
       COALESCE(SUM(p.amount), 0) AS revenue
FROM events e
LEFT JOIN bookings b ON b.event_id = e.id
LEFT JOIN payments p ON p.booking_id = b.id AND p.status = 'CAPTURED'
GROUP BY e.id, e.name
ORDER BY revenue DESC;

-- 3. Seats still available per price category for one event (here event 2).
SELECT category, price, COUNT(*) AS available
FROM seats
WHERE event_id = 2 AND status = 'AVAILABLE'
GROUP BY category, price
ORDER BY price DESC;

-- 4. Everything on one booking: seats, ticket codes and the payment.
SELECT b.booking_ref, b.customer_name, e.name AS event_name,
       s.row_label, s.seat_number, s.category, t.ticket_code, t.price,
       p.status AS payment_status, p.card_last4, p.paid_at
FROM bookings b
JOIN events   e ON e.id = b.event_id
JOIN tickets  t ON t.booking_id = b.id
JOIN seats    s ON s.id = t.seat_id
JOIN payments p ON p.booking_id = b.id
ORDER BY b.created_at DESC, s.row_label, s.seat_number;

-- ---------------------------------------------------------------------------
-- Integrity checks. Each one must return ZERO rows.
-- ---------------------------------------------------------------------------

-- 5. A seat sold twice. Impossible while UNIQUE (tickets.seat_id) exists.
SELECT seat_id, COUNT(*) AS tickets
FROM tickets
GROUP BY seat_id
HAVING COUNT(*) > 1;

-- 6. A seat marked BOOKED with no ticket, or a ticket on a seat not marked BOOKED.
SELECT s.id, s.status, t.id AS ticket_id
FROM seats s
LEFT JOIN tickets t ON t.seat_id = s.id
WHERE (s.status = 'BOOKED' AND t.id IS NULL)
   OR (s.status <> 'BOOKED' AND t.id IS NOT NULL);

-- 7. A booking whose total does not equal the sum of its ticket prices.
SELECT b.booking_ref, b.total_amount, SUM(t.price) AS ticket_sum
FROM bookings b
JOIN tickets t ON t.booking_id = b.id
GROUP BY b.id, b.booking_ref, b.total_amount
HAVING b.total_amount <> SUM(t.price);

-- 8. A ticket whose seat belongs to a different event than its booking.
SELECT t.ticket_code, b.event_id AS booking_event, s.event_id AS seat_event
FROM tickets t
JOIN bookings b ON b.id = t.booking_id
JOIN seats    s ON s.id = t.seat_id
WHERE b.event_id <> s.event_id;
