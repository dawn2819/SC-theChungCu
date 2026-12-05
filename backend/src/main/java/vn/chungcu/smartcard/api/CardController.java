package vn.chungcu.smartcard.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.chungcu.smartcard.api.dto.AccessDtos;
import vn.chungcu.smartcard.api.dto.CardDtos.CardPageResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.CardResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.IssueCardRequest;
import vn.chungcu.smartcard.api.dto.CardDtos.StatusUpdateRequest;
import vn.chungcu.smartcard.crypto.ManagementKeyProvider;
import vn.chungcu.smartcard.security.AuthPrincipal.AdminPrincipal;
import vn.chungcu.smartcard.service.CardService;

@RestController
@Validated
@RequestMapping("/api/v1/cards")
public class CardController {

    private final CardService cardService;
    private final ManagementKeyProvider managementKeyProvider;

    public CardController(CardService cardService, ManagementKeyProvider managementKeyProvider) {
        this.cardService = cardService;
        this.managementKeyProvider = managementKeyProvider;
    }

    public record ManagementPublicKeyResponse(String algorithm, String publicKeyPem) {}

    @GetMapping("/management-public-key")
    public ManagementPublicKeyResponse managementPublicKey() {
        return new ManagementPublicKeyResponse(
                "ECDSA_P256_SHA256", managementKeyProvider.getPublicKeyPem());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CardResponse issueCard(
            @Valid @RequestBody IssueCardRequest request,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return cardService.issueCard(request, admin.adminId());
    }

    @GetMapping
    public CardPageResponse listCards(
            @RequestParam(required = false) @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @RequestParam(required = false) @Pattern(regexp = "^(ACTIVE|LOCKED)$") String status,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return cardService.listCards(cardId, status, page, size);
    }

    @PatchMapping("/{cardId}/status")
    public CardResponse setStatus(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @Valid @RequestBody StatusUpdateRequest request,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return cardService.setStatus(cardId, request.status(), admin.adminId());
    }
}
