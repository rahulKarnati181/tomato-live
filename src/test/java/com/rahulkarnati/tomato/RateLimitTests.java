package com.rahulkarnati.tomato;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=test-only-secret-test-only-secret-1234",
        "app.webhook.secret=test-only", "app.eval.enabled=false"})
class RateLimitTests {
    @Value("${local.server.port}") int port;

    @Test
    void tooManyLoginsGet429() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        HttpRequest login = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"nobody@tomato.test\",\"password\":\"wrong\"}")).build();

        // the limit is 60 a minute; 121 requests pass it even if a new minute starts halfway
        List<HttpResponse<String>> replies = new ArrayList<>();
        for (int i = 0; i < 121; i++) replies.add(http.send(login, HttpResponse.BodyHandlers.ofString()));

        assertThat(replies.getFirst().statusCode()).isEqualTo(401);
        HttpResponse<String> blocked = replies.stream().filter(r -> r.statusCode() == 429).findFirst().orElseThrow();
        assertThat(blocked.body()).contains("RATE_LIMITED");
        assertThat(blocked.headers().firstValue("Retry-After")).isPresent();
    }
}