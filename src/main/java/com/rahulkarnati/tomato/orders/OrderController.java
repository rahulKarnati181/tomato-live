package com.rahulkarnati.tomato.orders;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.common.ApiException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService service;

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<OrderResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreateOrderRequest request) {
        if (key.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR", "Idempotency-Key must not be blank");
        }
        var result = service.create(request, key, CurrentUser.from(jwt).id());
        return ResponseEntity.status(result.isNew() ? 201 : 200).body(result.order());
    }

    @GetMapping("/{id}")
    public OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.get(id, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/status")
    public OrderResponse changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                      @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(id, request.status(), CurrentUser.from(jwt));
    }
}
