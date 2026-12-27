package com.rahulkarnati.tomato.support;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.orders.OrderRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/support")
@RequiredArgsConstructor
public class SupportController {

    public record AskRequest(
            @JsonAlias({"message", "query"}) @NotBlank @Size(max = 500) String question,
            @JsonProperty("order_id") @JsonAlias("orderId") UUID orderId) {}

    public record DelaysResponse(Map<DelayReport.Code, Long> summary, List<DelayReport> orders) {}

    private final SupportService support;
    private final OrderInsights insights;
    private final OrderRepository orders;

    @PostMapping("/ask")
    public SupportService.Answer ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AskRequest request) {
        return support.ask(request.question(), request.orderId(), CurrentUser.from(jwt));
    }

    // for ops: delayed orders among the latest 100, and how often each reason appears
    @GetMapping("/delays")
    @PreAuthorize("hasRole('ADMIN')")
    public DelaysResponse delays() {
        List<DelayReport> delayed = orders.findTop100ByOrderByCreatedAtDesc().stream()
                .map(o -> insights.delay(o.getId()))
                .filter(DelayReport::late)
                .toList();
        Map<DelayReport.Code, Long> summary = delayed.stream()
                .flatMap(d -> d.reasons().stream())
                .collect(Collectors.groupingBy(DelayReport.Reason::code, TreeMap::new, Collectors.counting()));
        return new DelaysResponse(summary, delayed);
    }
}