package com.serviceflow.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(
            @NotBlank @Size(max = 64) String username,
            @NotBlank @Size(max = 128) String password) {
    }

    public record UserProfileResponse(
            Long userId,
            String username,
            String displayName,
            List<String> roles,
            List<String> permissions,
            List<String> regions,
            boolean allRegions) {
    }

    public record LoginResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            UserProfileResponse user) {
    }
}
