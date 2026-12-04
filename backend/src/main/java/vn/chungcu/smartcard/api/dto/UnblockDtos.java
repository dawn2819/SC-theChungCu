package vn.chungcu.smartcard.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class UnblockDtos {
    private UnblockDtos() {}

    public record CreateUnblockRequest(
            @NotBlank @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String targetGateId
    ) {}

    public record UnblockResponse(
            UUID requestId,
            String cardId,
            String targetGateId,
            long sequence,
            String status,
            Instant requestedAt
    ) {}

    public record UnblockPageResponse(
            List<UnblockResponse> items,
            int page,
            int size,
            long total
    ) {}

    public record CommandResponse(
            UUID requestId,
            String cardId,
            String targetGateId,
            long sequence,
            String status,
            Instant requestedAt,
            String command,
            String commandSignature
    ) {}

    public record AckRequest(
            @NotBlank @Pattern(regexp = "^(SUCCEEDED|FAILED)$") String outcome,
            @NotBlank String receiptSignature
    ) {}
}
