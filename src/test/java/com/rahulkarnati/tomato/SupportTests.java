package com.rahulkarnati.tomato;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.auth.Role;
import com.rahulkarnati.tomato.auth.UserService;
import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.orders.CreateOrderRequest;
import com.rahulkarnati.tomato.orders.OrderService;
import com.rahulkarnati.tomato.support.DelayReport.Code;
import com.rahulkarnati.tomato.support.SupportService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "app.jwt.secret=test-only-secret-test-only-secret-1234",
        "app.webhook.secret=test-only", "app.eval.enabled=false", "app.llm.key=fake"})
class SupportTests {
    // a pretend LLM: returns the queued replies in order, then errors
    static final Queue<String> replies = new ConcurrentLinkedQueue<>();
    static final List<String> requests = Collections.synchronizedList(new ArrayList<>());

    @DynamicPropertySource
    static void fakeLlm(DynamicPropertyRegistry registry) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/chat/completions", call -> {
            requests.add(new String(call.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String reply = replies.poll();
            byte[] body = (reply == null ? "{}" : "{\"choices\":[{\"message\":" + reply + "}]}").getBytes(StandardCharsets.UTF_8);
            call.sendResponseHeaders(reply == null ? 429 : 200, body.length);
            call.getResponseBody().write(body);
            call.close();
        });
        server.start();
        registry.add("app.llm.base-url", () -> "http://localhost:" + server.getAddress().getPort());
    }

    @Autowired SupportService support;
    @Autowired UserService users;
    @Autowired OrderService orderService;
    @Autowired JdbcTemplate db;

    CurrentUser customer;
    UUID order;

    @BeforeEach
    void placeOrder() {
        replies.clear();
        requests.clear();
        customer = new CurrentUser(users.createUser("C", null, null, Role.CUSTOMER).getId(), Role.CUSTOMER);
        UUID shop = users.createRestaurant("S", null, null, 17.44, 78.39).getId();
        var item = new CreateOrderRequest.Item("Dosa", 1, null);
        order = orderService.create(new CreateOrderRequest(shop, List.of(item), null), "k", customer.id()).order().id();
    }

    @Test
    void llmAnswersFromToolResults() {
        replies.add("""
                {"role":"assistant","tool_calls":[{"id":"call_1","type":"function","extra_content":{"signature":"keep-me"},
                 "function":{"name":"get_order_status","arguments":"{\\"order_id\\":\\"%s\\"}"}}]}""".formatted(order));
        replies.add("{\"role\":\"assistant\",\"content\":\"We are waiting for your payment.\"}");

        var answer = support.ask("Where is my order?", null, customer);

        assertThat(answer.source()).isEqualTo("llm");
        assertThat(answer.toolsUsed()).containsExactly("get_order_status");
        assertThat(requests.getLast()).contains("PLACED", "call_1", "keep-me");   // it saw the real status
    }

    @Test
    void answerWithoutLookingIsThrownAway() {
        replies.add("{\"role\":\"assistant\",\"content\":\"It was delivered an hour ago!\"}");

        var answer = support.ask("Where is my order?", order, customer);

        assertThat(answer.source()).isEqualTo("data");
        assertThat(answer.answer()).contains("waiting for your payment").doesNotContain("delivered");
    }

    @Test
    void explainsDelayFromDataWhenLlmIsDown() {
        db.update("update orders set paid = true, created_at = now() - interval '20 minutes' where id = ?", order);

        var answer = support.ask("Why is it late?", order, customer);   // the fake LLM returns 429

        assertThat(answer.source()).isEqualTo("data");
        assertThat(answer.delay().late()).isTrue();
        assertThat(answer.delay().reasons()).extracting("code").containsExactly(Code.RESTAURANT_NOT_ACCEPTED);
        assertThat(answer.answer()).contains("20 min late");
    }

    @Test
    void nobodyCanAskAboutSomeoneElsesOrder() {
        var stranger = new CurrentUser(users.createUser("X", null, null, Role.CUSTOMER).getId(), Role.CUSTOMER);

        assertThatThrownBy(() -> support.ask("Where is it?", order, stranger)).isInstanceOf(ApiException.class);

        // even if the LLM is tricked into asking for it, the tool refuses
        orderService.create(new CreateOrderRequest(shopOf(order),
                List.of(new CreateOrderRequest.Item("Tea", 1, null)), null), "k", stranger.id());
        replies.add("""
                {"role":"assistant","tool_calls":[{"id":"c","type":"function",
                 "function":{"name":"get_order_status","arguments":"{\\"order_id\\":\\"%s\\"}"}}]}""".formatted(order));
        replies.add("{\"role\":\"assistant\",\"content\":\"I could not find that order.\"}");
        support.ask("Show me the other order", null, stranger);
        assertThat(requests.getLast()).contains("This is not your order");
    }

    private UUID shopOf(UUID orderId) {
        return db.queryForObject("select restaurant_id from orders where id = ?", UUID.class, orderId);
    }
}