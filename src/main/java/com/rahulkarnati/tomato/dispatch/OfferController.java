package com.rahulkarnati.tomato.dispatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.auth.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{id}/offers")
@PreAuthorize("hasRole('RIDER')")
@RequiredArgsConstructor
public class OfferController {

    public record OfferItem(@JsonProperty("offer_id") UUID offerId, @JsonProperty("order_id") UUID orderId) {}
    public record OffersResponse(List<OfferItem> offers) {}
    public record AcceptResponse(@JsonProperty("offer_id") UUID offerId,
                                 @JsonProperty("order_id") UUID orderId, OfferStatus status) {}

    private final DispatchService dispatch;
    private final OfferRepository offers;

    @GetMapping
    public OffersResponse list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        CurrentUser.from(jwt).requireSelf(id);
        return new OffersResponse(offers.findOpen(id, Instant.now()).stream()
                .map(o -> new OfferItem(o.getId(), o.getOrderId())).toList());
    }

    @PostMapping("/{offerId}/accept")
    public AcceptResponse accept(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                 @PathVariable UUID offerId) {
        CurrentUser.from(jwt).requireSelf(id);
        Offer offer = dispatch.accept(id, offerId);
        return new AcceptResponse(offer.getId(), offer.getOrderId(), offer.getStatus());
    }
}