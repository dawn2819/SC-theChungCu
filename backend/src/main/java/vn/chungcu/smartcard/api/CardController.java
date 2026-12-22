package vn.chungcu.smartcard.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
import vn.chungcu.smartcard.api.dto.CardDtos.HeadApproval;
import vn.chungcu.smartcard.api.dto.CardDtos.HouseholdChallengeRequest;
import vn.chungcu.smartcard.api.dto.CardDtos.HouseholdChallengeResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.ManualOpenCommand;
import vn.chungcu.smartcard.api.dto.CardDtos.ManualOpenRequest;
import vn.chungcu.smartcard.api.dto.CardDtos.ResidentNameRequest;
import vn.chungcu.smartcard.service.ManualOpenService;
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

    public CardController(CardService cardService, ManagementKeyProvider managementKeyProvider,
            ManualOpenService manualOpens) {
        this.manualOpens = manualOpens;
        this.cardService = cardService;
        this.managementKeyProvider = managementKeyProvider;
    }

    private final ManualOpenService manualOpens;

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
            @RequestParam(required = false) @Pattern(regexp = "^(ACTIVE|LOCKED|CANCELLED)$") String status,
            @RequestParam(required = false) @Size(max = 96) String q,
            @RequestParam(required = false) Boolean pinBlocked,
            @RequestParam(required = false) @Min(1) @Max(99) Integer floor,
            @RequestParam(required = false) @Pattern(regexp = "^[0-9]{3,4}$") String room,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return cardService.listCards(cardId, status, q, pinBlocked, floor, room, page, size);
    }

    @PostMapping("/household-challenges")
    public HouseholdChallengeResponse householdChallenge(@Valid @RequestBody HouseholdChallengeRequest request) {
        return cardService.startHouseholdChallenge(request);
    }

    @PostMapping("/{cardId}/household-lock")
    public CardResponse lockByHead(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @Valid @RequestBody HeadApproval approval,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return cardService.lockByHead(cardId, approval, admin.adminId());
    }

    @PatchMapping("/{cardId}/household-head")
    public CardResponse makeHead(@PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId) {
        return cardService.makeHead(cardId);
    }

    @PatchMapping("/{cardId}/resident")
    public CardResponse setResidentName(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @Valid @RequestBody ResidentNameRequest request
    ) {
        return cardService.setResidentName(cardId, request.residentName());
    }

    @PostMapping("/{cardId}/cancel")
    public CardResponse cancel(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return cardService.cancel(cardId, admin.adminId());
    }

    @PostMapping("/{cardId}/manual-open")
    public ManualOpenCommand manualOpen(
            @PathVariable @Pattern(regexp = AccessDtos.IDENTIFIER_REGEX) String cardId,
            @Valid @RequestBody ManualOpenRequest request,
            @AuthenticationPrincipal AdminPrincipal admin
    ) {
        return manualOpens.request(cardId, request, admin.adminId());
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
