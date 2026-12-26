package com.rahulkarnati.tomato.eval;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.auth.Role;
import com.rahulkarnati.tomato.auth.TokenService;
import com.rahulkarnati.tomato.auth.User;
import com.rahulkarnati.tomato.auth.UserService;
import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.location.LocationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@ConditionalOnProperty(name = "app.eval.enabled", havingValue = "true")
@RequiredArgsConstructor
public class EvalController {

    public record ActorsRequest(
            @PositiveOrZero @Max(1000) Integer riders,
            @PositiveOrZero @Max(1000) Integer restaurants,
            @PositiveOrZero @Max(1000) Integer customers,
            @Valid GeoPoint near,
            @JsonProperty("rider_capacity") @Min(1) @Max(10) Integer riderCapacity){}

    public record Actor(UUID id, String token) {}
    public record RiderActor(UUID id, String token, int capacity) {}
    public record ActorsResponse(List<RiderActor> riders, List<Actor> restaurants, List<Actor> customers) {}

    private final UserService userService;
    private final TokenService tokenService;
    private final LocationService locationService;

    @PostMapping("/api/eval/actors")
    @Transactional   // all actors are created, or none
    public ActorsResponse create(@Valid @RequestBody ActorsRequest request) {
        GeoPoint near = request.near() != null ? request.near() : new GeoPoint(17.44, 78.39);
        int capacity = request.riderCapacity() != null ? request.riderCapacity() : 2;

        List<RiderActor> riders = new ArrayList<>();
        for (int i = 1; i <= count(request.riders()); i++) {
            User u = userService.createRider("Rider " + i, null, null, capacity);
            locationService.update(u.getId(), near.lat() + offset(), near.lng() + offset());
            riders.add(new RiderActor(u.getId(), tokenService.issue(u), capacity));
        }
        List<Actor> restaurants = new ArrayList<>();
        for (int i = 1; i <= count(request.restaurants()); i++) {
            User u = userService.createRestaurant("Restaurant " + i, null, null,
                    near.lat() + offset(), near.lng() + offset());
            restaurants.add(new Actor(u.getId(), tokenService.issue(u)));
        }
        List<Actor> customers = new ArrayList<>();
        for (int i = 1; i <= count(request.customers()); i++) {
            User u = userService.createUser("Customer " + i, null, null, Role.CUSTOMER);
            customers.add(new Actor(u.getId(), tokenService.issue(u)));
        }
        return new ActorsResponse(riders, restaurants, customers);
    }

    private int count(Integer n) { return n == null ? 0 : n; }

    // up to about 1 km in either direction
    private double offset() { return ThreadLocalRandom.current().nextDouble(-0.009, 0.009); }
}