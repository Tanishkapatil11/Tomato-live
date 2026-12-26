package com.tomatolive.auth;

import com.tomatolive.common.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(
            @Email @NotBlank String email,
            @NotBlank @Size(max = 120) String name,
            @NotBlank @Size(min = 12, max = 72) String password,
            @NotNull Role role
    ) {}

    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record TokenResponse(String accessToken, String refreshToken, int expiresIn, Role role, UUID userId) {}

    public record ProfileResponse(UUID id, String email, String name, Role role, String phone) {}

    public record ProfilePatch(@NotBlank @Size(max = 120) String name, String phone) {}
}
