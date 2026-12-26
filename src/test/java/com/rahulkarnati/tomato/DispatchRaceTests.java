package com.rahulkarnati.tomato;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.auth.Role;
import com.rahulkarnati.tomato.auth.UserService;
import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.dispatch.DispatchService;
import com.rahulkarnati.tomato.dispatch.Offer;
import com.rahulkarnati.tomato.dispatch.OfferRepository;
import com.rahulkarnati.tomato.location.LocationService;
import com.rahulkarnati.tomato.orders.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "app.jwt.secret=test-only-secret-test-only-secret-1234",
        "app.webhook.secret=test-only", "app.eval.enabled=false"})
class DispatchRaceTests {
    @Autowired UserService users;
    @Autowired OrderService orderService;
    @Autowired DispatchService dispatch;
    @Autowired OfferRepository offers;
    @Autowired LocationService locations;
    @Autowired JdbcTemplate db;

    UUID customer;
    double lat, lng;
    static int area = 0;

    @BeforeEach
    void newArea() {   // each test gets its own area, far from the others
        lat = 10 + area++;
        lng = 78;
        customer = users.createUser("C", null, null, Role.CUSTOMER).getId();
    }

    @Test
    void parallelDispatchNeverDoubleAssignsOrOverloads() throws Exception {
        List<UUID> riders = new ArrayList<>();
        for (int i = 0; i < 20; i++) riders.add(rider(2));
        List<UUID> orders = new ArrayList<>();
        for (int i = 0; i < 40; i++) orders.add(readyOrder());   // exactly as many as fit

        // every rider keeps polling, and sends each accept twice at the same time
        try (ExecutorService pool = Executors.newFixedThreadPool(40)) {
            waitUntil(() -> {
                for (UUID r : riders)
                    for (Offer o : offers.findOpen(r, Instant.now()))
                        for (int i = 0; i < 2; i++) pool.submit(() -> dispatch.accept(r, o.getId()));
                return count("select count(*) from orders where rider_id is not null and drop_lat = ?", lat + 0.01) == 40;
            });
        }

        for (UUID o : orders)
            assertThat(count("select count(*) from offers where status = 'ACCEPTED' and order_id = ?", o)).isEqualTo(1);
        for (UUID r : riders) {
            assertThat(count("select count(*) from orders where rider_id = ?", r)).isEqualTo(2);
            assertThat(count("select active_orders from riders where id = ?", r)).isEqualTo(2);
        }
    }

    @Test
    void acceptAfterTimeoutIsRejectedAndNextRiderIsAsked() {
        UUID first = rider(1);
        UUID order = readyOrder();
        waitUntil(() -> offers.countOpen(first, Instant.now()) == 1);
        Offer late = offers.findOpen(first, Instant.now()).getFirst();
        UUID second = rider(1);

        db.update("update offers set expires_at = now() - interval '1 second' where id = ?", late.getId());

        assertThat(codeOf(() -> dispatch.accept(first, late.getId()))).isEqualTo("OFFER_EXPIRED");
        waitUntil(() -> offers.countOpen(second, Instant.now()) == 1);
        dispatch.accept(second, offers.findOpen(second, Instant.now()).getFirst().getId());
        assertThat(count("select count(*) from orders where id = ? and rider_id = ?", order, second)).isEqualTo(1);
    }

    @Test
    void riderCannotGoOverCapacityWithTwoAcceptsAtOnce() throws Exception {
        UUID rider = rider(2);
        readyOrder();
        readyOrder();
        waitUntil(() -> offers.countOpen(rider, Instant.now()) == 2);
        List<Offer> both = offers.findOpen(rider, Instant.now());
        db.update("update riders set capacity = 1 where id = ?", rider);   // force the clash

        List<Callable<String>> accepts = both.stream()
                .map(o -> (Callable<String>) () -> codeOf(() -> dispatch.accept(rider, o.getId()))).toList();
        List<String> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (Future<String> f : pool.invokeAll(accepts)) results.add(f.get());
        }
        assertThat(results).containsExactlyInAnyOrder("OK", "RIDER_AT_CAPACITY");
    }

    @Test
    void cancellingFreesTheRider() {
        UUID rider = rider(1);
        UUID order = readyOrder();
        waitUntil(() -> offers.countOpen(rider, Instant.now()) == 1);
        dispatch.accept(rider, offers.findOpen(rider, Instant.now()).getFirst().getId());
        assertThat(count("select active_orders from riders where id = ?", rider)).isEqualTo(1);

        orderService.changeStatus(order, OrderStatus.CANCELLED, new CurrentUser(UUID.randomUUID(), Role.ADMIN));
        assertThat(count("select active_orders from riders where id = ?", rider)).isZero();
    }

    // ---- helpers ----

    private UUID rider(int capacity) {
        UUID id = users.createRider("R", null, null, capacity).getId();
        locations.update(id, lat, lng);
        return id;
    }

    private UUID readyOrder() {
        UUID restaurant = users.createRestaurant("S", null, null, lat, lng).getId();
        var item = new CreateOrderRequest.Item("Dosa", 1, null);
        var request = new CreateOrderRequest(restaurant, List.of(item), new GeoPoint(lat + 0.01, lng));
        UUID id = orderService.create(request, UUID.randomUUID().toString(), customer).order().id();
        db.update("update orders set paid = true where id = ?", id);
        CurrentUser owner = new CurrentUser(restaurant, Role.RESTAURANT);
        orderService.changeStatus(id, OrderStatus.ACCEPTED, owner);
        orderService.changeStatus(id, OrderStatus.READY, owner);
        return id;
    }

    private String codeOf(Runnable action) {
        try {
            action.run();
            return "OK";
        } catch (ApiException e) {
            return e.getCode();
        }
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    private void waitUntil(BooleanSupplier condition) {
        Instant end = Instant.now().plus(Duration.ofSeconds(20));
        while (!condition.getAsBoolean()) {
            if (Instant.now().isAfter(end)) throw new AssertionError("Timed out");
            try { Thread.sleep(50); } catch (InterruptedException e) { throw new RuntimeException(e); }
        }
    }
}