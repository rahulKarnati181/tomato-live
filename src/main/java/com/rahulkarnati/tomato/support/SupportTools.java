package com.rahulkarnati.tomato.support;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.orders.OrderRepository;
import com.rahulkarnati.tomato.orders.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// the only things the LLM can do: all read-only, and always as the logged-in user
@Component
@RequiredArgsConstructor
public class SupportTools {
    private final OrderService orderService;
    private final OrderRepository orderRepository;
    private final OrderInsights orderInsights;

    private static final Map<String, Object> NO_INPUT = Map.of("type", "object", "properties", Map.of());
    private static final Map<String, Object> ORDER_ID = Map.of(
            "type", "object",
            "properties", Map.of("order_id", Map.of("type", "string", "description", "The order's UUID")),
            "required", List.of("order_id"));

    public static final List<Object> DEFINITIONS = List.of(
            tool("find_my_orders", "Lists the customer's 5 latest orders. Use it when no order id is known.", NO_INPUT),
            tool("get_order_status", "Current status, rider and ETA of one order. Use it for 'where is my order?'", ORDER_ID),
            tool("get_delay_reasons", "Whether one order is late, by how much, and why. Use it for 'why is it late?'", ORDER_ID));

    public Object run(String name, String orderId, CurrentUser user) {
        try {
            return switch (name) {
                case "find_my_orders" -> orderRepository.findTop5ByCustomerIdOrderByCreatedAtDesc(user.id()).stream()
                        .map(o -> Map.of("order_id", o.getId(), "status", o.getStatus(), "placed_at", o.getCreatedAt()))
                        .toList();
                case "get_order_status" -> orderInsights.facts(allowed(orderId, user));
                case "get_delay_reasons" -> orderInsights.delay(allowed(orderId, user));
                default -> Map.of("error", "Unknown tool");
            };
        } catch (ApiException e) {
            return Map.of("error", e.getMessage());
        } catch (IllegalArgumentException e) {
            return Map.of("error", "order_id must be a valid UUID");
        }
    }

    // throws 404 or 403 unless this user may see the order, whatever the LLM asked for
    public UUID allowed(String orderId, CurrentUser user) {
        UUID id = UUID.fromString(orderId);
        orderService.get(id, user);
        return id;
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> input) {
        return Map.of("type", "function",
                "function", Map.of("name", name, "description", description, "parameters", input));
    }
}