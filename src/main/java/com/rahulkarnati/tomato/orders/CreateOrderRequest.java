package com.rahulkarnati.tomato.orders;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.common.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @JsonProperty("restaurant_id") @JsonAlias("restaurantId") @NotNull UUID restaurantId,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> items,
        @JsonProperty("drop_location") @JsonAlias("dropLocation") @Valid GeoPoint dropLocation) {

    public record Item(
            @NotBlank String name,
            @JsonAlias("qty") @NotNull @Min(1) @Max(100) Integer quantity,
            @DecimalMin("0") @Digits(integer = 4, fraction = 2) BigDecimal price) {}
}