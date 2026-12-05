# SeatSync — High-Concurrency Event Ticketing and Conflict-Free Reservation Engine

UCS553 Enterprise Web Application mini project. A Java web application that sells event seats to
many customers at once without ever double-booking a seat, and without ever charging a customer
for a seat they don't get.

## The problem

When a popular show goes on sale, thousands of people click the same seat in the same second. A
naive booking system either sells one seat twice, or protects itself by locking database rows for
the whole checkout, which turns the traffic spike into a connection-pool outage.

## How the engine solves it

| Stage | What happens | Guarantee |
|---|---|---|
| 1. Hold | Seats are locked in an in-memory table for 10 minutes, **then** re-read to confirm they are unsold. Nothing is written to the database. | `ConcurrentHashMap.compute` is atomic per key: of N racers exactly one wins, with no global lock. Locking before verifying closes the check-then-lock gap. |
| 2. Pay | The hold is extended past the gateway's latency, then the card is charged **outside** any transaction. | Slow third-party I/O never pins a database connection or holds row locks. |
| 3. Commit | One short transaction re-verifies every seat and writes booking + tickets + payment. If it fails after the charge, the charge is **refunded** (compensation). | `@Version` optimistic locking plus `UNIQUE(tickets.seat_id)` make double booking impossible even if the hold were bypassed. |

Abandoned checkouts cost nothing: the hold lives only in memory and expires on its own.

**Live updates without a refetch storm.** Writers only *mark* the seats they changed. Every 200 ms
a publisher drains the marks and pushes one small delta per event over Server-Sent Events. Viewers
never re-download the seat map, so load grows with the number of changes, not the number of viewers.

**Security.** Spring Security guards the back office (bcrypt staff login). Every POST/DELETE needs
a CSRF token, and every page has a strict Content-Security-Policy (no inline scripts), deny-framing
and a referrer policy. The session cookie is `SameSite=Lax`/`HttpOnly`. A per-IP token bucket runs
before security, ticket pages mask the customer's email, and the H2 web console is disabled.

**Tickets.** Every seat gets a printable ticket with a Code 39 (ISO/IEC 16388) barcode. Check
any booking's barcodes against ZXing with
`python docs/verify_barcode.py http://localhost:8080/bookings/<ref>`.

## Running it

Requires JDK 17. No database server is needed: H2 runs embedded in MySQL-compatibility mode.

```powershell
mvn clean verify
```

```powershell
java -jar target/seatsync.jar --spring.profiles.active=demo
```

Open <http://localhost:8080>.

- `/` — the line-up
- `/events/{id}` — live seat map (open it in two browsers to watch holds appear in real time)
- `/admin` — back office. The `demo` profile sets a fixed staff password (see
  `src/main/resources/application-demo.properties`). Without that profile, a random password is
  generated at start-up and printed once in the log; set `ADMIN_PASSWORD` to choose your own.

### Test cards

The payment gateway is simulated. No real card data is accepted, and only the last four digits
are stored.

| Number | Outcome |
|---|---|
| `4539578763621486` | captured |
| `4539111111110000` | declined — insufficient funds |
| `4539111111151111` | declined — card expired |
| `1234567812345678` | declined — fails the Luhn check |

## Testing

```powershell
mvn clean verify
```

68 tests, all passing: 61 under Surefire and 7 under Failsafe. `mvn test` alone skips
`ConcurrentBookingIT`, because Surefire ignores `*IT` classes.

Highlights:
- `SeatLockManagerTest` — 200 threads race for one seat; exactly one wins.
- `ConcurrentBookingIT` — 100 customers through the full flow give exactly one booking, one
  charge and no refunds. A seat sold behind a customer's back is refunded in full.
- `ReservationServiceTest` — the check-then-lock gap is closed, and a failed refund is never
  reported as a refund.
- `SeatApiControllerTest` — CSRF is enforced, the back office requires sign-in, and the security
  headers are present.
- `SeatMapBroadcasterTest` — 40,000 change marks under concurrent draining; none lost.
- `DatabaseScriptTest` — the SQL scripts in `database/` build the same 2,172 seats as the Java
  seeder, and the schema itself rejects a double-sold seat.

### Live load test

A single-file Java program; nothing needs building:

```powershell
java docs/LoadTest.java http://localhost:8080 7 200
```

Each simulated customer gets its own session and CSRF token, waits at a latch, and all of them
fire together at one seat. Start the server with a raised per-IP limit first, since every client
shares this machine's address:

```powershell
java -jar target/seatsync.jar --ticketing.rate-limit.capacity=1000 --ticketing.rate-limit.refill-per-second=1000
```

Recorded results are in [docs/test-evidence.txt](docs/test-evidence.txt): 200 clients fired
within 4.08 ms, giving 1 booking and 0 refunds.

## The demo line-up

Seeded once into an empty database (it does not change between refreshes). These are demo
listings for a college project, not real ticket sales.

| Event | Kind | Venue | Seats |
|---|---|---|---|
| Mumbai Street Food Festival: Chef's Table | Food & drink | Mahalaxmi Racecourse Pavilion, Mumbai | 72 |
| Ado Live in Mumbai | Concert | NSCI Dome, Mumbai | 504 |
| Prateek Kuhad: Unplugged | Concert | Kamani Auditorium, New Delhi | 112 |
| Mumbai Comic Con: Main Stage | Convention | Jio World Convention Centre, Mumbai | 336 |
| India Cosplay Championship: Grand Finals | Convention | BIEC, Bengaluru | 180 |
| Zakir Khan: Live | Comedy | Siri Fort Auditorium, New Delhi | 264 |
| Arijit Singh: Live in Concert | Concert | Jawaharlal Nehru Stadium, New Delhi | 704 |

Each has its own VIP / Gold / Silver prices. To start over with a fresh line-up, stop the app and
delete the `data/` folder.

## Database script

`database/` holds the SQL for submission and for running on a real MySQL 8 server:

| File | Purpose |
|---|---|
| `schema.sql` | The five tables, with primary keys, foreign keys, `UNIQUE` and `CHECK` constraints |
| `seed.sql` | The seven-event demo line-up (2,172 seats), the same as the Java seeder |
| `queries.sql` | Sales and revenue reports, plus four integrity checks that must return no rows |

`schema.sql` is the single source of truth. Maven packages it into the jar, Spring runs it at
start-up (it only creates missing tables), and `ddl-auto=validate` makes Hibernate refuse to start
if any entity disagrees with the tables. To load it into MySQL instead:

```powershell
mysql -u root -p -e "CREATE DATABASE seatsync"
```

```powershell
Get-Content database\schema.sql, database\seed.sql | mysql -u root -p seatsync
```

## Report

`docs/SeatSync_Project_Report.docx` (and `.pdf`) is generated by `docs/build_report.py` from the
screenshots and diagrams in `docs/screenshots/` and `docs/diagrams/`.

## Project layout

```
src/main/java/com/tiet/ticketing/
├── barcode/Code39.java            ISO/IEC 16388 encoder -> SVG path
├── bootstrap/DataSeeder.java      seeds the 7-event demo line-up on first start
│                                  (database/seed.sql is the same line-up in SQL)
├── config/                        SecurityConfig, typed properties, lock-manager wiring
├── domain/                        Event, Seat, Booking, Ticket, Payment + enums
├── dto/                           API records (SeatMapView, SeatDelta, HoldResponse, ...)
├── exception/                     business exceptions, each with an HTTP status and code
├── lock/SeatLockManager.java      the concurrency core: plain Java, no Spring
├── repository/                    Spring Data JPA repositories
├── service/                       ReservationService (hold/pay/commit/refund),
│                                  BookingCommitService, SeatMapService, SeatMapBroadcaster,
│                                  SeatUpdatePublisher, HoldSweeper, payment gateway
└── web/                           controllers, rate limiter, error handling
src/main/resources/templates/      Thymeleaf pages built from fragments/chrome.html
src/main/resources/static/         box-office stylesheet, seat-map and print scripts
```

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `spring.jpa.hibernate.ddl-auto` | `validate` | schema comes from `database/schema.sql`; Hibernate only checks it |
| `ticketing.hold-ttl` | `10m` | how long a seat stays held during checkout |
| `ticketing.sweep-interval` | `PT5S` | how often expired holds are swept |
| `ticketing.broadcast-interval` | `PT0.2S` | how often seat changes are pushed as one delta |
| `ticketing.max-seats-per-holder` | `6` | anti-scalping limit per customer per event |
| `ticketing.payment-latency` | `400ms` | simulated gateway latency |
| `ticketing.rate-limit.capacity` | `40` | per-IP burst on `/api/**` and `/bookings/**` |
| `ticketing.rate-limit.refill-per-second` | `20` | per-IP refill rate |
| `ticketing.admin.username` | `boxoffice` | back-office user |
| `ticketing.admin.password` | `${ADMIN_PASSWORD:}` | empty means generate one at start-up |
