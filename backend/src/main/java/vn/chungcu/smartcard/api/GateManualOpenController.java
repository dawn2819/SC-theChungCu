package vn.chungcu.smartcard.api;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.chungcu.smartcard.api.dto.CardDtos.ManualOpenCommand;
import vn.chungcu.smartcard.security.AuthPrincipal.GatePrincipal;
import vn.chungcu.smartcard.service.ManualOpenService;

@RestController
public class GateManualOpenController {

    private final ManualOpenService manualOpens;

    public GateManualOpenController(ManualOpenService manualOpens) {
        this.manualOpens = manualOpens;
    }

    @PostMapping("/api/v1/gate/manual-opens/claim")
    public ResponseEntity<ManualOpenCommand> claim(@AuthenticationPrincipal GatePrincipal gate) {
        return manualOpens.claim(gate.gateId())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
