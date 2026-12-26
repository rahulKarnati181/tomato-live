package com.rahulkarnati.tomato.orders;

import jakarta.validation.constraints.NotNull;

public record StatusRequest(@NotNull OrderStatus status) {}
