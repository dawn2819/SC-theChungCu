package vn.chungcu.smartcard.api.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.Instant;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(
            @NotBlank String username,
            @NotBlank String password
    ) {}

    public record SessionResponse(
            String accessToken,
            String tokenType,
            Instant expiresAt
    ) {}
}
