package com.rahulkarnati.tomato.common;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

public record GeoPoint(
        @NotNull @DecimalMin("-85") @DecimalMax("85") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng
) {}