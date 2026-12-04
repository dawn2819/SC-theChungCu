package vn.chungcu.smartcard.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.chungcu.smartcard.api.dto.AccessDtos;
import vn.chungcu.smartcard.api.dto.AccessDtos.ChallengeResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.DecisionResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.EventPageResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.OfflineSyncRequest;
import vn.chungcu.smartcard.api.dto.AccessDtos.StartChallengeRequest;
import vn.chungcu.smartcard.api.dto.AccessDtos.SyncReceiptResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.VerifyRequest;
import vn.chungcu.smartcard.security.AuthPrincipal.GatePrincipal;
import vn.chungcu.smartcard.service.AccessService;

@RestController
@Validated
@RequestMapping("/api/v1/access")
public class AccessController {

    private final AccessService accessService;

    public AccessController(AccessService accessService) {
        this.accessService = accessService;
    }

    @PostMapping("/challenges")
    public ChallengeResponse startSwipe(
            @Valid @RequestBody StartChallengeRequest request,
            @AuthenticationPrincipal GatePrincipal gate
    ) {
        return accessService.startSwipe(gate.gateId(), request);
    }

    @PostMapping("/verify")
    public DecisionResponse verifySwipe(
            @Valid @RequestBody VerifyRequest request,
            @AuthenticationPrincipal GatePrincipal gate
    ) {
        return accessService.verifySwipe(gate.gateId(), request);
    }

    @PostMapping("/events/sync")
    public SyncReceiptResponse syncEvent(
            @Valid @RequestBody OfflineSyncRequest request,
            @AuthenticationPrincipal GatePrincipal gate
    ) {
        return accessService.syncEvent(gate.gateId(), request);
    }

    @GetMapping("/events")
    public EventPageResponse listEvents(
            @RequestParam(required = false) @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @RequestParam(required = false) @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String gateId,
            @RequestParam(required = false) @Pattern(regexp = "^(IN|OUT)$") String direction,
            @RequestParam(required = false) @Pattern(regexp = "^(ALLOW|DENY)$") String result,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return accessService.listEvents(cardId, gateId, direction, result, from, to, page, size);
    }
}
