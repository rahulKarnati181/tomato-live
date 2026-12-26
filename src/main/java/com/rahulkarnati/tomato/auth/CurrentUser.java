package com.rahulkarnati.tomato.auth;

import com.rahulkarnati.tomato.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

public record CurrentUser(UUID id, Role role) {
    public static CurrentUser from(Jwt jwt) {
        return new CurrentUser(UUID.fromString(jwt.getSubject()),
                Role.valueOf(jwt.getClaimAsString("role")));
    }

    public void requireSelf(UUID expectedId) {
        if (!id.equals(expectedId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You can only do this for yourself");
        }
    }
}
