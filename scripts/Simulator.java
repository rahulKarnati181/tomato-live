import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// Runs a busy evening against the API: riders move and accept offers while orders come in.
// Usage: WEBHOOK_SECRET=... java scripts/Simulator.java [baseUrl] [orders] [riders] [secondsToSpreadOrders]
public class Simulator {
    static final double LAT = 17.44, LNG = 78.39;
    static final int CAPACITY = 2;
    static final HttpClient http = HttpClient.newHttpClient();
    static final Semaphore connections = new Semaphore(60);   // requests in flight at once

    static String base;
    static String secret;
    static final Map<String, Long> readyAt = new ConcurrentHashMap<>();
    static final Map<String, String> riderOf = new ConcurrentHashMap<>();
    static final Queue<Long> waits = new ConcurrentLinkedQueue<>();
    static final AtomicInteger created = new AtomicInteger(), delivered = new AtomicInteger(),
            doubleAssigned = new AtomicInteger(), overCapacity = new AtomicInteger(), errors = new AtomicInteger();
    static volatile boolean running = true;

    record Actor(String id, String token) {}
    record Reply(int status, String body) {}

    public static void main(String[] args) throws Exception {
        base = args.length > 0 ? args[0] : "http://localhost:8080";
        int orders = args.length > 1 ? Integer.parseInt(args[1]) : 200;
        int riders = args.length > 2 ? Integer.parseInt(args[2]) : 100;
        int seconds = args.length > 3 ? Integer.parseInt(args[3]) : 60;
        secret = System.getenv("WEBHOOK_SECRET");
        if (secret == null) throw new IllegalStateException("Set WEBHOOK_SECRET first");

        Reply actors = call("POST", "/api/eval/actors", null, """
                {"riders":%d,"restaurants":10,"customers":20,"near":{"lat":%s,"lng":%s},"rider_capacity":%d}"""
                .formatted(riders, LAT, LNG, CAPACITY));
        if (actors.status() != 200) throw new IllegalStateException("Could not create actors: " + actors);
        List<Actor> riderList = actors(actors.body(), "riders");
        List<Actor> shops = actors(actors.body(), "restaurants");
        List<Actor> customers = actors(actors.body(), "customers");
        System.out.printf("%d riders, %d orders over %d s against %s%n", riders, orders, seconds, base);

        long start = System.currentTimeMillis();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (Actor rider : riderList) pool.submit(() -> ride(rider));
            for (int i = 0; i < orders; i++) {
                Actor customer = customers.get(i % customers.size()), shop = shops.get(i % shops.size());
                long delay = i * seconds * 1000L / orders;
                pool.submit(() -> { Thread.sleep(delay); placeOrder(customer, shop); return null; });
            }
            long limit = start + (seconds + 180) * 1000L;
            while (delivered.get() < orders && System.currentTimeMillis() < limit) {
                Thread.sleep(5000);
                System.out.printf("%4d s  created %d  assigned %d  delivered %d%n",
                        (System.currentTimeMillis() - start) / 1000, created.get(), riderOf.size(), delivered.get());
            }
            running = false;
        }

        List<Long> sorted = waits.stream().sorted().toList();
        System.out.println("---------------------------------");
        System.out.printf("Delivered          %d of %d%n", delivered.get(), orders);
        System.out.printf("Double assignments %d%n", doubleAssigned.get());
        System.out.printf("Over capacity      %d%n", overCapacity.get());
        System.out.printf("Failed requests    %d%n", errors.get());
        if (!sorted.isEmpty()) System.out.printf("READY to accepted  median %.1f s, 95%% under %.1f s%n",
                sorted.get(sorted.size() / 2) / 1000.0, sorted.get((int) (sorted.size() * 0.95)) / 1000.0);
        boolean ok = delivered.get() == orders && doubleAssigned.get() == 0 && overCapacity.get() == 0;
        System.out.println(ok ? "PASS" : "FAIL");
        System.exit(ok ? 0 : 1);
    }

    // customer orders, payment webhook arrives, restaurant accepts and cooks
    static void placeOrder(Actor customer, Actor shop) throws Exception {
        Reply order = call("POST", "/api/orders", customer.token(), """
                {"restaurant_id":"%s","items":[{"name":"Biryani","quantity":1,"price":250}]}""".formatted(shop.id()));
        String id = field(order.body(), "id");
        pay(id);
        status(id, shop.token(), "ACCEPTED");
        readyAt.put(id, System.currentTimeMillis());
        status(id, shop.token(), "READY");
        created.incrementAndGet();
    }

    static void pay(String orderId) throws Exception {
        String body = """
                {"id":"evt_%s","type":"payment.succeeded","data":{"order_id":"%s","amount":250}}""".formatted(orderId, orderId);
        long t = System.currentTimeMillis() / 1000;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((t + "." + body).getBytes()));
        call("POST", "/api/payments/webhook", null, body, "X-Signature", "t=" + t + ",v1=" + signature);
    }

    // one rider: every second look for offers and move a little, every 5 seconds send the location
    static Void ride(Actor rider) throws Exception {
        String path = "/api/riders/" + rider.id();
        double lat = LAT, lng = LNG;
        Deque<String> bag = new ArrayDeque<>();
        int step = 0;
        Thread.sleep(ThreadLocalRandom.current().nextInt(5000));   // riders don't all ping at the same moment

        for (int tick = 0; running; tick++) {
            if (tick % 5 == 0) call("POST", path + "/location", rider.token(), "{\"lat\":%s,\"lng\":%s}".formatted(lat, lng));

            Matcher offers = Pattern.compile("\"offer_id\":\"([^\"]+)\",\"order_id\":\"([^\"]+)\"")
                    .matcher(call("GET", path + "/offers", rider.token(), null).body());
            while (offers.find()) {
                String order = offers.group(2);
                if (call("POST", path + "/offers/" + offers.group(1) + "/accept", rider.token(), null).status() != 200) continue;
                if (riderOf.putIfAbsent(order, rider.id()) != null) doubleAssigned.incrementAndGet();
                bag.add(order);
                if (bag.size() > CAPACITY) overCapacity.incrementAndGet();
                waits.add(System.currentTimeMillis() - readyAt.get(order));
            }

            if (bag.isEmpty()) {   // wander around while free
                lat += ThreadLocalRandom.current().nextDouble(-0.0005, 0.0005);
                lng += ThreadLocalRandom.current().nextDouble(-0.0005, 0.0005);
            } else if (++step == 3) {   // a trip is squeezed into 8 seconds
                status(bag.peek(), rider.token(), "PICKED_UP");
            } else if (step == 8) {
                String done = bag.poll();   // before the request: the server frees the slot at once
                status(done, rider.token(), "DELIVERED");
                delivered.incrementAndGet();
                step = 0;
            } else {
                lat += 0.001;
                lng += 0.001;
            }
            if (bag.isEmpty() && step == 0 && lat > LAT + 0.02) { lat = LAT; lng = LNG; }
            Thread.sleep(1000);
        }
        return null;
    }

    static void status(String order, String token, String status) throws Exception {
        call("POST", "/api/orders/" + order + "/status", token, "{\"status\":\"" + status + "\"}");
    }

    static Reply call(String method, String path, String token, String body, String... header) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (header.length > 0) request.headers(header);
        connections.acquire();
        try {
            var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                if (errors.incrementAndGet() <= 5) System.out.println(method + " " + path + " -> " + response.statusCode() + " " + response.body());
            }
            return new Reply(response.statusCode(), response.body());
        } finally {
            connections.release();
        }
    }

    // small JSON helpers, so the script needs no libraries
    static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(json);
        if (!m.find()) throw new IllegalStateException("No " + name + " in " + json);
        return m.group(1);
    }

    static List<Actor> actors(String json, String group) {
        String part = json.substring(json.indexOf("\"" + group + "\":["));
        part = part.substring(0, part.indexOf(']'));
        List<Actor> found = new ArrayList<>();
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\",\"token\":\"([^\"]+)\"").matcher(part);
        while (m.find()) found.add(new Actor(m.group(1), m.group(2)));
        return found;
    }
}