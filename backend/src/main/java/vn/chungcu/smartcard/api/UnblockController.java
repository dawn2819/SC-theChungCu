package vn.chungcu.smartcard.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.chungcu.smartcard.api.dto.AccessDtos;
import vn.chungcu.smartcard.api.dto.UnblockDtos.AckRequest;
import vn.chungcu.smartcard.api.dto.UnblockDtos.CommandResponse;
import vn.chungcu.smartcard.api.dto.UnblockDtos.CreateUnblockRequest;
import vn.chungcu.smartcard.api.dto.UnblockDtos.UnblockPageResponse;
import vn.chungcu.smartcard.api.dto.UnblockDtos.UnblockResponse;
import vn.chungcu.smartcard.security.AuthPrincipal.AdminPrincipal;
import vn.chungcu.smartcard.security.AuthPrincipal.GatePrincipal;
import vn.chungcu.smartcard.service.UnblockService;

@RestController
@Validated
@RequestMapping("/api/v1")
public class UnblockController {

    private final UnblockService unblockService;

    public UnblockController(UnblockService unblockService) {
        this.unblockService = unblockService;
    }

    @PostMapping("/cards/{cardId}/pin-unblock-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public UnblockResponse requestUnblock(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @Valid @RequestBody CreateUnblockRequest request,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return unblockService.requestUnblock(cardId, request.targetGateId(), admin.adminId());
    }

    @GetMapping("/cards/{cardId}/pin-unblock-requests")
    public UnblockPageResponse listUnblocks(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return unblockService.listUnblocks(cardId, page, size);
    }

    @GetMapping("/gate/cards/{cardId}/pin-unblock-requests/next")
    public ResponseEntity<CommandResponse> getCommand(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @AuthenticationPrincipal GatePrincipal gate
    ) {
        return unblockService.getNextCommand(gate.gateId(), cardId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/gate/pin-unblock-requests/{requestId}/ack")
    public UnblockResponse ackCommand(
            @PathVariable @Pattern(regexp = AccessDtos.LOWERCASE_UUID_REGEX) String requestId,
            @Valid @RequestBody AckRequest request,
            @AuthenticationPrincipal GatePrincipal gate
    ) {
        return unblockService.ackCommand(gate.gateId(), requestId, request);
    }
}
