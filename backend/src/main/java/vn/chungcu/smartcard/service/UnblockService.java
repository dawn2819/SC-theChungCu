package vn.chungcu.smartcard.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.api.dto.UnblockDtos.AckRequest;
import vn.chungcu.smartcard.api.dto.UnblockDtos.CommandResponse;
import vn.chungcu.smartcard.api.dto.UnblockDtos.UnblockPageResponse;
import vn.chungcu.smartcard.api.dto.UnblockDtos.UnblockResponse;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.crypto.CryptoUtil;
import vn.chungcu.smartcard.crypto.EcKeyService;
import vn.chungcu.smartcard.crypto.ManagementKeyProvider;

@Service
public class UnblockService {

    private static final long MAX_UNBLOCK_SEQUENCE = 4_294_967_295L;

    private final JdbcClient jdbc;
    private final ManagementKeyProvider managementKeyProvider;
    private final EcKeyService ecKeyService;

    public UnblockService(
            JdbcClient jdbc,
            ManagementKeyProvider managementKeyProvider,
            EcKeyService ecKeyService
    ) {
        this.jdbc = jdbc;
        this.managementKeyProvider = managementKeyProvider;
        this.ecKeyService = ecKeyService;
    }

    @Transactional
    public UnblockResponse requestUnblock(String cardId, String targetGateId, UUID adminId) {
        var lastSeqOpt = jdbc.sql("""
                SELECT last_unblock_seq
                FROM cards
                WHERE card_id = :cardId
                FOR UPDATE
                """)
                .param("cardId", cardId)
                .query(Long.class)
                .optional();

        if (lastSeqOpt.isEmpty()) {
            throw ApiException.notFound("Khong tim thay the.");
        }

        Integer gateExists = jdbc.sql("SELECT COUNT(*) FROM gates WHERE gate_id = :gateId AND enabled = TRUE")
                .param("gateId", targetGateId)
                .query(Integer.class)
                .single();
        if (gateExists == 0) {
            throw ApiException.notFound("Khong tim thay cong dich.");
        }

        Integer pendingCount = jdbc.sql("""
                SELECT COUNT(*)
                FROM pin_unblock_requests
                WHERE card_id = :cardId AND status = 'PENDING'
                """)
                .param("cardId", cardId)
                .query(Integer.class)
                .single();
        if (pendingCount > 0) {
            throw ApiException.conflict("The da co yeu cau mo khoa PIN dang cho.");
        }

        long nextSeq = lastSeqOpt.get() + 1L;
        if (nextSeq > MAX_UNBLOCK_SEQUENCE) {
            throw ApiException.conflict("Vuot qua gioi han so thu tu mo khoa PIN.");
        }

        UUID requestId = UUID.randomUUID();
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);
        String command = buildUnblockCommand(requestId, cardId, targetGateId, nextSeq);
        byte[] commandSig = managementKeyProvider.signAscii(command);

        jdbc.sql("UPDATE cards SET last_unblock_seq = :seq WHERE card_id = :cardId")
                .param("seq", nextSeq)
                .param("cardId", cardId)
                .update();

        try {
            jdbc.sql("""
                    INSERT INTO pin_unblock_requests (
                        request_id, card_id, target_gate_id, requested_by,
                        sequence, status, command_signature, requested_at
                    ) VALUES (
                        :requestId, :cardId, :targetGateId, :requestedBy,
                        :sequence, 'PENDING', :commandSignature, :requestedAt
                    )
                    """)
                    .param("requestId", requestId)
                    .param("cardId", cardId)
                    .param("targetGateId", targetGateId)
                    .param("requestedBy", adminId)
                    .param("sequence", nextSeq)
                    .param("commandSignature", commandSig)
                    .param("requestedAt", ts)
                    .update();
        } catch (DuplicateKeyException ex) {
            throw ApiException.conflict("Trung yeu cau mo khoa PIN dang cho.");
        }

        jdbc.sql("""
                INSERT INTO admin_actions (
                    action_id, admin_id, card_id, action, unblock_request_id, created_at
                ) VALUES (
                    :actionId, :adminId, :cardId, 'REQUEST_PIN_UNBLOCK', :requestId, :createdAt
                )
                """)
                .param("actionId", UUID.randomUUID())
                .param("adminId", adminId)
                .param("cardId", cardId)
                .param("requestId", requestId)
                .param("createdAt", ts)
                .update();

        return new UnblockResponse(requestId, cardId, targetGateId, nextSeq, "PENDING", now);
    }

    @Transactional(readOnly = true)
    public UnblockPageResponse listUnblocks(String cardId, int page, int size) {
        Integer cardExists = jdbc.sql("SELECT COUNT(*) FROM cards WHERE card_id = :cardId")
                .param("cardId", cardId)
                .query(Integer.class)
                .single();
        if (cardExists == 0) {
            throw ApiException.notFound("Khong tim thay the.");
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM pin_unblock_requests WHERE card_id = :cardId")
                .param("cardId", cardId)
                .query(Long.class)
                .single();

        List<UnblockResponse> items = jdbc.sql("""
                SELECT request_id, card_id, target_gate_id, sequence, status, requested_at
                FROM pin_unblock_requests
                WHERE card_id = :cardId
                ORDER BY sequence DESC
                LIMIT :limit OFFSET :offset
                """)
                .param("cardId", cardId)
                .param("limit", size)
                .param("offset", (long) (page - 1) * size)
                .query((rs, rowNum) -> new UnblockResponse(
                        rs.getObject("request_id", UUID.class),
                        rs.getString("card_id"),
                        rs.getString("target_gate_id"),
                        rs.getLong("sequence"),
                        rs.getString("status"),
                        rs.getTimestamp("requested_at").toInstant()
                ))
                .list();

        return new UnblockPageResponse(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public Optional<CommandResponse> getNextCommand(String gateId, String cardId) {
        return jdbc.sql("""
                SELECT request_id, card_id, target_gate_id, sequence, status, requested_at, command_signature
                FROM pin_unblock_requests
                WHERE card_id = :cardId
                  AND target_gate_id = :gateId
                  AND status = 'PENDING'
                ORDER BY requested_at ASC
                LIMIT 1
                """)
                .param("cardId", cardId)
                .param("gateId", gateId)
                .query((rs, rowNum) -> {
                    UUID reqId = rs.getObject("request_id", UUID.class);
                    String cId = rs.getString("card_id");
                    String targetGate = rs.getString("target_gate_id");
                    long seq = rs.getLong("sequence");
                    String command = buildUnblockCommand(reqId, cId, targetGate, seq);
                    return new CommandResponse(
                            reqId,
                            cId,
                            targetGate,
                            seq,
                            rs.getString("status"),
                            rs.getTimestamp("requested_at").toInstant(),
                            command,
                            CryptoUtil.encodeBase64(rs.getBytes("command_signature"))
                    );
                })
                .optional();
    }

    @Transactional
    public UnblockResponse ackCommand(String gateId, String requestIdStr, AckRequest request) {
        UUID requestId = UUID.fromString(requestIdStr);
        byte[] receiptBytes;
        try {
            receiptBytes = CryptoUtil.decodeBase64Strict(request.receiptSignature());
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalidInput("Chu ky bien nhan Base64 khong hop le.");
        }

        var rowOpt = jdbc.sql("""
                SELECT request_id, card_id, target_gate_id, sequence, status, requested_at, receipt_signature
                FROM pin_unblock_requests
                WHERE request_id = :requestId
                FOR UPDATE
                """)
                .param("requestId", requestId)
                .query((rs, rowNum) -> new UnblockRow(
                        rs.getObject("request_id", UUID.class),
                        rs.getString("card_id"),
                        rs.getString("target_gate_id"),
                        rs.getLong("sequence"),
                        rs.getString("status"),
                        rs.getTimestamp("requested_at").toInstant(),
                        rs.getBytes("receipt_signature")
                ))
                .optional();

        if (rowOpt.isEmpty()) {
            throw ApiException.notFound("Khong tim thay yeu cau mo khoa.");
        }

        UnblockRow row = rowOpt.get();
        if (!row.targetGateId().equals(gateId)) {
            throw ApiException.forbidden("Tu choi quyen truy cap.");
        }

        if (!"PENDING".equals(row.status())) {
            if (row.status().equals(request.outcome()) && Arrays.equals(row.receiptSignature(), receiptBytes)) {
                return new UnblockResponse(
                        row.requestId(),
                        row.cardId(),
                        row.targetGateId(),
                        row.sequence(),
                        row.status(),
                        row.requestedAt()
                );
            }
            throw ApiException.conflict("Bien nhan mau thuan voi ket qua da chot.");
        }

        byte[] cardPublicKeySpki = jdbc.sql("SELECT public_key_spki FROM cards WHERE card_id = :cardId")
                .param("cardId", row.cardId())
                .query(byte[].class)
                .single();

        String ackPayload = buildAckPayload(
                row.requestId(),
                row.cardId(),
                row.targetGateId(),
                row.sequence(),
                request.outcome()
        );

        if (!ecKeyService.verifyDerSignature(cardPublicKeySpki, ackPayload, receiptBytes)) {
            throw ApiException.forbidden("Chu ky bien nhan cua the khong hop le.");
        }

        Instant completedAt = Instant.now();
        jdbc.sql("""
                UPDATE pin_unblock_requests
                SET status = :status, receipt_signature = :receiptSignature, completed_at = :completedAt
                WHERE request_id = :requestId
                """)
                .param("status", request.outcome())
                .param("receiptSignature", receiptBytes)
                .param("completedAt", Timestamp.from(completedAt))
                .param("requestId", row.requestId())
                .update();

        if ("SUCCEEDED".equals(request.outcome())) {
            // Thẻ đã ký biên nhận mở khóa: PIN trở lại đủ số lần thử.
            jdbc.sql("""
                    UPDATE cards
                    SET pin_blocked = FALSE, pin_state_changed_at = :completedAt
                    WHERE card_id = :cardId
                    """)
                    .param("completedAt", Timestamp.from(completedAt))
                    .param("cardId", row.cardId())
                    .update();
        }

        return new UnblockResponse(
                row.requestId(),
                row.cardId(),
                row.targetGateId(),
                row.sequence(),
                request.outcome(),
                row.requestedAt()
        );
    }

    public static String buildUnblockCommand(UUID requestId, String cardId, String targetGateId, long sequence) {
        return "SC1-UNBLOCK|" + requestId + "|" + cardId + "|" + targetGateId + "|" + sequence;
    }

    public static String buildAckPayload(
            UUID requestId,
            String cardId,
            String targetGateId,
            long sequence,
            String outcome
    ) {
        return "SC1-ACK|" + requestId + "|" + cardId + "|" + targetGateId + "|" + sequence + "|" + outcome;
    }

    private record UnblockRow(
            UUID requestId,
            String cardId,
            String targetGateId,
            long sequence,
            String status,
            Instant requestedAt,
            byte[] receiptSignature
    ) {}
}
