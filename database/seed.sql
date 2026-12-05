-- =============================================================================
-- SeatSync: demo line-up (7 events, 2,172 seats)
--
-- Run after schema.sql on an EMPTY database. This is the same line-up the
-- application seeds on its first start (bootstrap/DataSeeder.java); the
-- DatabaseScriptTest checks that the two produce identical seat grids.
-- Event dates are relative to the day the script runs.
--
-- Target: MySQL 8.0+ (also runs on H2 in MySQL-compatibility mode).
-- =============================================================================

INSERT INTO events (name, artist, type, venue, city, starts_at, description) VALUES
('Mumbai Street Food Festival: Chef''s Table', 'Twelve kitchens, one long table', 'FOOD',
 'Mahalaxmi Racecourse Pavilion', 'Mumbai',
 TIMESTAMPADD(MINUTE, 7 * 1440 + 19 * 60, CAST(CURRENT_DATE AS DATETIME)),
 'A seated tasting menu: twelve courses from twelve of the city''s best street-food stalls.'),
('Ado Live in Mumbai', 'Ado', 'CONCERT',
 'NSCI Dome', 'Mumbai',
 TIMESTAMPADD(MINUTE, 12 * 1440 + 19 * 60 + 30, CAST(CURRENT_DATE AS DATETIME)),
 'The Japanese singer''s first show in India. The front rows will be gone in seconds.'),
('Prateek Kuhad: Unplugged', 'Prateek Kuhad', 'CONCERT',
 'Kamani Auditorium', 'New Delhi',
 TIMESTAMPADD(MINUTE, 15 * 1440 + 20 * 60, CAST(CURRENT_DATE AS DATETIME)),
 'An intimate acoustic set, just a guitar, a piano and a quiet room.'),
('Mumbai Comic Con: Main Stage', 'Comic Con India', 'CONVENTION',
 'Jio World Convention Centre', 'Mumbai',
 TIMESTAMPADD(MINUTE, 18 * 1440 + 11 * 60, CAST(CURRENT_DATE AS DATETIME)),
 'Reserved seats for the main-stage panels, premieres and celebrity Q&As.'),
('India Cosplay Championship: Grand Finals', 'Comic Con India', 'CONVENTION',
 'Bangalore International Exhibition Centre', 'Bengaluru',
 TIMESTAMPADD(MINUTE, 25 * 1440 + 15 * 60, CAST(CURRENT_DATE AS DATETIME)),
 'Forty finalists, one stage, and the national title on the line.'),
('Zakir Khan: Live', 'Zakir Khan', 'COMEDY',
 'Siri Fort Auditorium', 'New Delhi',
 TIMESTAMPADD(MINUTE, 30 * 1440 + 20 * 60 + 30, CAST(CURRENT_DATE AS DATETIME)),
 'Two hours of new material. Phones stay in pockets.'),
('Arijit Singh: Live in Concert', 'Arijit Singh', 'CONCERT',
 'Jawaharlal Nehru Stadium', 'New Delhi',
 TIMESTAMPADD(MINUTE, 40 * 1440 + 19 * 60, CAST(CURRENT_DATE AS DATETIME)),
 'The biggest show of the season: 22 rows of seating in front of the stage.');

-- Seat grids are generated rather than listed: two small helper tables describe
-- each venue (rows, seats per row, how many front rows are VIP and Gold, and
-- the three prices), and one INSERT ... SELECT expands them into seats.
CREATE TABLE seed_numbers (n INT NOT NULL PRIMARY KEY);
INSERT INTO seed_numbers (n) VALUES
 (1),(2),(3),(4),(5),(6),(7),(8),(9),(10),(11),(12),(13),(14),(15),(16),
 (17),(18),(19),(20),(21),(22),(23),(24),(25),(26),(27),(28),(29),(30),(31),(32);

CREATE TABLE seed_venues (
    event_name    VARCHAR(120)  NOT NULL PRIMARY KEY,
    row_count     INT           NOT NULL,
    seats_per_row INT           NOT NULL,
    vip_rows      INT           NOT NULL,
    gold_rows     INT           NOT NULL,
    vip_price     DECIMAL(10,2) NOT NULL,
    gold_price    DECIMAL(10,2) NOT NULL,
    silver_price  DECIMAL(10,2) NOT NULL
);
INSERT INTO seed_venues VALUES
('Mumbai Street Food Festival: Chef''s Table',  6, 12, 1, 2,  2500, 1800, 1200),
('Ado Live in Mumbai',                         18, 28, 3, 6,  9500, 5500, 2800),
('Prateek Kuhad: Unplugged',                    8, 14, 2, 3,  4500, 2999, 1499),
('Mumbai Comic Con: Main Stage',               14, 24, 2, 5,  3999, 1999,  999),
('India Cosplay Championship: Grand Finals',   10, 18, 2, 3,  1499,  899,  499),
('Zakir Khan: Live',                           12, 22, 2, 4,  3000, 1800,  999),
('Arijit Singh: Live in Concert',              22, 32, 3, 7, 12000, 6000, 2500);

-- Rows are lettered A, B, C ... from the stage back: VIP first, then Gold, then Silver.
INSERT INTO seats (event_id, row_label, seat_number, category, price, status, version)
SELECT e.id,
       SUBSTRING('ABCDEFGHIJKLMNOPQRSTUVWXYZ', r.n, 1),
       s.n,
       CASE WHEN r.n <= v.vip_rows               THEN 'VIP'
            WHEN r.n <= v.vip_rows + v.gold_rows THEN 'GOLD'
            ELSE 'SILVER' END,
       CASE WHEN r.n <= v.vip_rows               THEN v.vip_price
            WHEN r.n <= v.vip_rows + v.gold_rows THEN v.gold_price
            ELSE v.silver_price END,
       'AVAILABLE',
       0
FROM events e
JOIN seed_venues  v ON v.event_name = e.name
JOIN seed_numbers r ON r.n <= v.row_count
JOIN seed_numbers s ON s.n <= v.seats_per_row
ORDER BY e.id, r.n, s.n;

DROP TABLE seed_venues;
DROP TABLE seed_numbers;
