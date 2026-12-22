package vn.chungcu.smartcard.service;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.api.dto.CardDtos.ManualOpenCommand;
import vn.chungcu.smartcard.api.dto.CardDtos.ManualOpenRequest;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.crypto.CryptoUtil;

/** Ban quản lý mở cửa thay thẻ trong trường hợp bất khả kháng, luôn kèm lý do. */
@Service
public class ManualOpenService {

    private static final Duration TTL = Duration.ofSeconds(60);

    private final JdbcClient jdbc;

    public ManualOpenService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public ManualOpenCommand request(String cardId, ManualOpenRequest request, UUID adminId) {
        String status = jdbc.sql("SELECT status FROM cards WHERE card_id = :cardId")
                .param("cardId", cardId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Khong tim thay doi tuong."));
        if ("CANCELLED".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "CARD_CANCELLED", "The da huy vinh vien.");
        }
        boolean gateExists = jdbc.sql("SELECT COUNT(*) FROM gates WHERE gate_id = :gateId AND enabled")
                .param("gateId", request.gateId())
                .query(Integer.class)
                .single() > 0;
        if (!gateExists) {
            throw ApiException.notFound("Khong tim thay cong.");
        }
        UUID requestId = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.sql("""
                INSERT INTO manual_opens (request_id, card_id, gate_id, direction, reason, requested_by,
                                          requested_at, expires_at)
                VALUES (:id, :cardId, :gateId, :direction, :reason, :adminId, :now, :expiresAt)
                """)
                .param("id", requestId)
                .param("cardId", cardId)
                .param("gateId", request.gateId())
                .param("direction", request.direction())
                .param("reason", request.reason().trim())
                .param("adminId", adminId)
                .param("now", Timestamp.from(now))
                .param("expiresAt", Timestamp.from(now.plus(TTL)))
                .update();
        jdbc.sql("""
                INSERT INTO admin_actions (action_id, admin_id, card_id, action, created_at)
                VALUES (:actionId, :adminId, :cardId, 'MANUAL_OPEN', :now)
                """)
                .param("actionId", UUID.randomUUID())
                .param("adminId", adminId)
                .param("cardId", cardId)
                .param("now", Timestamp.from(now))
                .update();
        return new ManualOpenCommand(requestId, cardId, request.direction());
    }

    /** Cổng nhận lệnh đang chờ (mỗi lệnh đúng một lần) và ghi luôn lượt ra vào. */
    @Transactional
    public Optional<ManualOpenCommand> claim(String gateId) {
        Instant now = Instant.now();
        Optional<ManualOpenCommand> next = jdbc.sql("""
                SELECT request_id, card_id, direction FROM manual_opens
                WHERE gate_id = :gateId AND opened_at IS NULL AND expires_at > :now
                ORDER BY requested_at LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
                .param("gateId", gateId)
                .param("now", Timestamp.from(now))
                .query((rs, rowNum) -> new ManualOpenCommand(
                        rs.getObject("request_id", UUID.class), rs.getString("card_id"), rs.getString("direction")))
                .optional();
        next.ifPresent(command -> {
            jdbc.sql("UPDATE manual_opens SET opened_at = :now WHERE request_id = :id")
                    .param("now", Timestamp.from(now))
                    .param("id", command.requestId())
                    .update();
            jdbc.sql("""
                    INSERT INTO access_events (event_id, presented_card_id, gate_id, direction, occurred_at,
                                               received_at, source, result, reason_code, request_hash)
                    VALUES (:id, :cardId, :gateId, :direction, :now, :now, 'MANAGER', 'ALLOW', 'MANUAL_OPEN', :hash)
                    """)
                    .param("id", command.requestId())
                    .param("cardId", command.cardId())
                    .param("gateId", gateId)
                    .param("direction", command.direction())
                    .param("now", Timestamp.from(now))
                    .param("hash", CryptoUtil.sha256Utf8(command.requestId().toString()))
                    .update();
        });
        return next;
    }
}
