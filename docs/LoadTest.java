import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live concurrency proof against a running SeatSync server.
 * <p>
 * N independent customers, each with its own HTTP session and CSRF token, are parked on a latch
 * and released at the same instant to book the same seat. The program reports how far apart the
 * requests really fired, how many bookings resulted, and whether anyone was charged without
 * getting the seat.
 * <p>
 * Single-file program, run straight from source with the JDK (no build step):
 * <pre>java docs/LoadTest.java http://localhost:8080 3 50</pre>
 * Every client shares this machine's IP, so run the server with a raised per-IP rate limit, or
 * the limiter will (correctly) shed part of the burst.
 */
public class LoadTest {

    private static final Pattern FREE_SEAT = Pattern.compile(
            "\\{\"id\":(\\d+),\"label\":\"([A-Z]+\\d+)\"[^}]*?\"status\":\"AVAILABLE\"");
    private static final Pattern SEAT_STATUS = Pattern.compile("\\{\"id\":%d,[^}]*?\"status\":\"(\\w+)\"");
    private static final Pattern FIELD = Pattern.compile("\"(\\w+)\":\"([^\"]*)\"");
    private static final Pattern SUCCESS = Pattern.compile("\"success\":(true|false)");

    record Outcome(String result, long firedNanos, String bookingRef) { }

    public static void main(String[] args) throws Exception {
        String base = args.length > 0 ? args[0] : "http://localhost:8080";
        long eventId = args.length > 1 ? Long.parseLong(args[1]) : 3;
        int clients = args.length > 2 ? Integer.parseInt(args[2]) : 50;

        HttpClient probe = HttpClient.newHttpClient();
        String map = get(probe, base + "/api/events/" + eventId + "/seats").body();
        Matcher free = FREE_SEAT.matcher(map);
        if (!free.find()) {
            throw new IllegalStateException("No free seat on event " + eventId);
        }
        long seatId = Long.parseLong(free.group(1));
        String seatLabel = free.group(2);
        System.out.printf("Target seat : %s (id %d) on event %d%n", seatLabel, seatId, eventId);
        System.out.printf("Clients     : %d, each with its own session and CSRF token%n%n", clients);

        ExecutorService pool = Executors.newFixedThreadPool(clients);
        CountDownLatch ready = new CountDownLatch(clients);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<Outcome>> futures = new ArrayList<>();

        for (int i = 0; i < clients; i++) {
            int n = i;
            futures.add(pool.submit(() -> customer(base, eventId, seatId, n, ready, gate)));
        }

        ready.await();               // every customer has a session and a token
        long released = System.nanoTime();
        gate.countDown();            // ...and they all go at once

        Map<String, Integer> tally = new TreeMap<>();
        List<String> refs = new ArrayList<>();
        long first = Long.MAX_VALUE;
        long last = Long.MIN_VALUE;
        for (Future<Outcome> f : futures) {
            Outcome o = f.get();
            tally.merge(o.result(), 1, Integer::sum);
            if (o.bookingRef() != null) {
                refs.add(o.bookingRef());
            }
            first = Math.min(first, o.firedNanos());
            last = Math.max(last, o.firedNanos());
        }
        long finished = System.nanoTime();
        pool.shutdown();

        System.out.println("=== Outcomes ===");
        tally.forEach((k, v) -> System.out.printf("  %-28s %3d%n", k, v));
        System.out.printf("%nRequests fired within    : %.2f ms of each other%n", (last - first) / 1e6);
        System.out.printf("Whole race took          : %.0f ms%n", (finished - released) / 1e6);
        System.out.printf("Bookings created         : %d %s%n", refs.size(), refs);
        int refunded = tally.entrySet().stream()
                .filter(e -> e.getKey().contains("REFUND")).mapToInt(Map.Entry::getValue).sum();
        System.out.printf("Charged then refunded    : %d%n", refunded);

        String after = get(probe, base + "/api/events/" + eventId + "/seats").body();
        Matcher status = Pattern.compile(String.format(SEAT_STATUS.pattern(), seatId)).matcher(after);
        String finalStatus = status.find() ? status.group(1) : "?";
        System.out.printf("Seat %s final status     : %s%n%n", seatLabel, finalStatus);

        boolean pass = refs.size() == 1 && "BOOKED".equals(finalStatus) && refunded == 0;
        System.out.println(pass
                ? "RESULT: PASS - exactly one customer booked the seat, and nobody paid for a seat they lost."
                : "RESULT: FAIL");
        System.exit(pass ? 0 : 1);
    }

    private static Outcome customer(String base, long eventId, long seatId, int n,
                                    CountDownLatch ready, CountDownLatch gate) throws Exception {
        HttpClient http = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())   // a session of its own, like a separate browser
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        Map<String, String> session = fields(get(http, base + "/api/session").body());
        String header = session.get("csrfHeader");
        String token = session.get("csrfToken");

        ready.countDown();
        gate.await();
        long fired = System.nanoTime();

        HttpResponse<String> hold = post(http, base + "/api/events/" + eventId + "/holds",
                "{\"seatIds\":[" + seatId + "]}", header, token);
        if (hold.statusCode() != 200) {
            return new Outcome(hold.statusCode() + " " + fields(hold.body()).get("code") + " (at hold)", fired, null);
        }
        Matcher ok = SUCCESS.matcher(hold.body());
        if (ok.find() && ok.group(1).equals("false")) {
            return new Outcome("LOST_RACE (at hold)", fired, null);
        }

        String body = "{\"customerName\":\"Load Tester " + n + "\",\"customerEmail\":\"tester" + n
                + "@example.com\",\"cardNumber\":\"4539578763621486\",\"cvv\":\"123\"}";
        HttpResponse<String> checkout = post(http, base + "/api/events/" + eventId + "/checkout",
                body, header, token);
        if (checkout.statusCode() == 200) {
            return new Outcome("BOOKED", fired, fields(checkout.body()).get("bookingRef"));
        }
        return new Outcome(checkout.statusCode() + " " + fields(checkout.body()).get("code") + " (at checkout)", fired, null);
    }

    private static HttpResponse<String> get(HttpClient http, String url) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient http, String url, String json,
                                             String csrfHeader, String csrfToken) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(url))
                        .header("Content-Type", "application/json")
                        .header(csrfHeader, csrfToken)
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> fields(String json) {
        Map<String, String> out = new TreeMap<>();
        Matcher m = FIELD.matcher(json);
        while (m.find()) {
            out.putIfAbsent(m.group(1), m.group(2));
        }
        return out;
    }
}
