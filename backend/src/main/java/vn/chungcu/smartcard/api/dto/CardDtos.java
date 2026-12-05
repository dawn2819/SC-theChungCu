package vn.chungcu.smartcard.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;

public final class CardDtos {
    private CardDtos() {}

    public record IssueCardRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{1,32}$") String cardId,
            @NotBlank @Pattern(regexp = "^ECDSA_P256_SHA256$") String algorithm,
            @NotBlank String publicKeyPem
    ) {}

    public record CardResponse(
            String cardId,
            String algorithm,
            String status,
            Instant issuedAt,
            /** Thẻ đã khóa PIN (nhập sai quá số lần) theo báo cáo gần nhất của trạm. */
            boolean pinBlocked
    ) {}

    public record CardPageResponse(
            List<CardResponse> items,
            int page,
            int size,
            long total
    ) {}

    public record StatusUpdateRequest(
            @NotBlank @Pattern(regexp = "^(ACTIVE|LOCKED)$") String status
    ) {}
}
