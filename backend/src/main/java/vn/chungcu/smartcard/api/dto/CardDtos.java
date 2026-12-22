package vn.chungcu.smartcard.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CardDtos {
    private CardDtos() {}

    /** floor và roomNo đi cùng nhau; bỏ trống cả hai thì thẻ không thuộc hộ nào. */
    public record IssueCardRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{1,32}$") String cardId,
            @NotBlank @Pattern(regexp = "^(RSA_SHA256|ECDSA_P256_SHA256)$") String algorithm,
            @NotBlank String publicKeyPem,
            @Min(1) @Max(99) Integer floor,
            @Min(1) @Max(99) Integer roomNo,
            @Valid HeadApproval approval,
            @Size(max = 96) String residentName
    ) {}

    public record ResidentNameRequest(@Size(max = 96) String residentName) {}

    /** Chữ ký của thẻ chủ hộ trên thử thách do máy chủ phát. */
    public record HeadApproval(
            @NotBlank @Pattern(regexp = AccessDtos.LOWERCASE_UUID_REGEX) String challengeId,
            @NotBlank String signature
    ) {}

    public record HouseholdChallengeRequest(
            @NotBlank @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String headCardId,
            @NotBlank @Pattern(regexp = "^(ADD_MEMBER|LOCK_MEMBER)$") String action,
            @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String targetCardId
    ) {}

    public record HouseholdChallengeResponse(UUID challengeId, String payload, Instant expiresAt) {}

    public record ManualOpenRequest(
            @NotBlank @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String gateId,
            @NotBlank @Pattern(regexp = "^(IN|OUT)$") String direction,
            @NotBlank @Size(max = 200) String reason
    ) {}

    public record ManualOpenCommand(UUID requestId, String cardId, String direction) {}

    public record CardResponse(
            String cardId,
            String algorithm,
            String status,
            Instant issuedAt,
            /** Thẻ đã khóa PIN (nhập sai quá số lần) theo báo cáo gần nhất của trạm. */
            boolean pinBlocked,
            Integer floor,
            String room,
            Integer memberNo,
            boolean householdHead,
            String residentName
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
