package com.rahulkarnati.tomato.location;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

public record LocationRequest(
        // Redis GEO only supports latitudes up to about 85
        @JsonAlias("latitude") @NotNull @DecimalMin("-85") @DecimalMax("85") Double lat,
        @JsonAlias({"longitude", "lon"}) @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng )
{}
