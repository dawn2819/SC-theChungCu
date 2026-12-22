package vn.chungcu.smartcard.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AccessDtos {
    private AccessDtos() {}

    public static final String LOWERCASE_UUID_REGEX =
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";
    public static final String IDENTIFIER_REGEX = "^[A-Za-z0-9_-]{1,32}$";

    public record StartChallengeRequest(
            @NotBlank @Pattern(regexp = LOWERCASE_UUID_REGEX) String eventId,
            @NotBlank @Pattern(regexp = IDENTIFIER_REGEX) String cardId,
            @NotBlank @Pattern(regexp = "^(IN|OUT)$") String direction
    ) {}

    public record ChallengeResponse(
            UUID eventId,
            String cardId,
            String direction,
            String gateId,
            UUID challengeId,
            String nonce,
            Instant expiresAt,
            String payload
    ) {}

    public record VerifyRequest(
            @NotBlank @Pattern(regexp = LOWERCASE_UUID_REGEX) String eventId,
            @NotBlank @Pattern(regexp = LOWERCASE_UUID_REGEX) String challengeId,
            @NotBlank String signature
    ) {}

    public record DecisionResponse(
            UUID eventId,
            String result,
            String reasonCode,
            boolean duplicate,
            boolean openDoor
    ) {}

    public record OfflineSyncRequest(
            @NotBlank @Pattern(regexp = LOWERCASE_UUID_REGEX) String eventId,
            @NotBlank @Pattern(regexp = IDENTIFIER_REGEX) String cardId,
            /** {@code null} khi PIN được nhập tại trạm, ngoài lượt quẹt ra/vào (chỉ với PIN_INVALID, PIN_BLOCKED). */
            @Pattern(regexp = "^(IN|OUT)$") String direction,
            @NotNull Instant occurredAt,
            @NotBlank @Pattern(regexp = "^(PIN_INVALID|PIN_BLOCKED|NETWORK_OFFLINE|CARD_REMOVED)$") String reasonCode
    ) {}

    public record SyncReceiptResponse(
            UUID eventId,
            boolean duplicate,
            boolean openDoor
    ) {}

    public record EventResponse(
            UUID eventId,
            String cardId,
            String direction,
            String gateId,
            Instant occurredAt,
            Instant receivedAt,
            String source,
            String result,
            String reasonCode,
            String room,
            Integer memberNo,
            String residentName
    ) {}

    public record EventPageResponse(
            List<EventResponse> items,
            int page,
            int size,
            long total
    ) {}
}
