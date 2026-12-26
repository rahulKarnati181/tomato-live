package com.rahulkarnati.tomato;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=test-only-secret-test-only-secret-1234",
        "app.webhook.secret=test-only", "app.eval.enabled=true"})
class TrackingTests {
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate db;

    final HttpClient http = HttpClient.newHttpClient();
    final ObjectMapper json = new ObjectMapper();

    @Test
    void customerSeesStatusLocationAndEtaUntilDelivery() throws Exception {
        JsonNode actors = json.readTree(call("POST", "/api/eval/actors", null, """
                {"riders":1,"restaurants":1,"customers":2,"near":{"lat":17.44,"lng":78.39}}""").body());
        JsonNode rider = actors.at("/riders/0"), shop = actors.at("/restaurants/0");
        String customer = actors.at("/customers/0/token").asString();
        String stranger = actors.at("/customers/1/token").asString();
        String riderToken = rider.get("token").asString(), riderPath = "/api/riders/" + rider.get("id").asString();

        String order = json.readTree(call("POST", "/api/orders", customer, """
                {"restaurant_id":"%s","items":[{"name":"Dosa","quantity":1}],
                 "drop_location":{"lat":17.46,"lng":78.41}}""".formatted(shop.get("id").asString())).body())
                .get("id").asString();
        db.update("update orders set paid = true where id = ?::uuid", order);

        assertThat(call("GET", "/api/orders/" + order + "/track", stranger, null).statusCode()).isEqualTo(403);
        assertThat(call("GET", "/api/orders/" + order + "/track", null, null).statusCode()).isEqualTo(401);

        List<String> events = new CopyOnWriteArrayList<>();
        Thread watcher = Thread.startVirtualThread(() -> watch(order, customer, events));
        waitFor(events, "PLACED");

        status(order, shop.get("token").asString(), "ACCEPTED");
        status(order, shop.get("token").asString(), "READY");
        waitFor(events, "READY");

        JsonNode offer = null;
        for (int i = 0; i < 50 && offer == null; i++) {
            Thread.sleep(100);
            offer = json.readTree(call("GET", riderPath + "/offers", riderToken, null).body()).at("/offers").get(0);
        }
        call("POST", riderPath + "/offers/" + offer.get("offer_id").asString() + "/accept", riderToken, null);
        waitFor(events, rider.get("id").asString());

        status(order, riderToken, "PICKED_UP");
        call("POST", riderPath + "/location", riderToken, "{\"lat\":17.45,\"lng\":78.40}");
        waitFor(events, "17.4500");   // Redis rounds slightly: 17.45000...
        int far = eta(events);
        call("POST", riderPath + "/location", riderToken, "{\"lat\":17.459,\"lng\":78.409}");
        waitFor(events, "17.4590");
        assertThat(eta(events)).isLessThan(far);   // closer rider, shorter wait

        status(order, riderToken, "DELIVERED");
        watcher.join(5000);
        assertThat(watcher.isAlive()).isFalse();   // the server closes the stream itself
        assertThat(events.getLast()).contains("DELIVERED");
    }

    private void watch(String order, String token, List<String> events) {
        try {
            http.send(request("GET", "/api/orders/" + order + "/track", token, null), HttpResponse.BodyHandlers.ofLines())
                    .body().filter(line -> line.startsWith("data:")).forEach(events::add);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private int eta(List<String> events) {
        return json.readTree(events.getLast().substring(5)).get("eta_seconds").asInt();
    }

    private void waitFor(List<String> events, String text) throws InterruptedException {
        for (int i = 0; i < 50; i++) {
            if (!events.isEmpty() && events.getLast().contains(text)) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Never saw " + text + " in " + events);
    }

    private void status(String order, String token, String status) throws Exception {
        assertThat(call("POST", "/api/orders/" + order + "/status", token, "{\"status\":\"" + status + "\"}")
                .statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> call(String method, String path, String token, String body) throws Exception {
        return http.send(request(method, path, token, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String method, String path, String token, String body) {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", "tracking-test")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return builder.build();
    }
}