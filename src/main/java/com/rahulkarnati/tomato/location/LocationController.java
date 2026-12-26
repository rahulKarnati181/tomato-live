package com.rahulkarnati.tomato.location;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.auth.Role;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{id}/location")
@RequiredArgsConstructor
public class LocationController {
    private final LocationService locations;
    private final ApplicationEventPublisher applicationEventPublisher;

    @PostMapping
    @PreAuthorize("hasRole('RIDER')")
    public Map<String, String> ping(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                    @Valid @RequestBody LocationRequest request) {
        CurrentUser.from(jwt).requireSelf(id);
        locations.update(id, request.lat(), request.lng());
        applicationEventPublisher.publishEvent(new RiderMoved(id));
        return Map.of("status", "ok");
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('RIDER', 'ADMIN')")
    public RiderLocation get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        CurrentUser user = CurrentUser.from(jwt);
        if (user.role() == Role.RIDER) user.requireSelf(id);
        return locations.find(id);
    }
}