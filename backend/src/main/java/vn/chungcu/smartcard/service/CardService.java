package vn.chungcu.smartcard.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.api.dto.CardDtos.CardPageResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.CardResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.IssueCardRequest;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.crypto.EcKeyService;

@Service
public class CardService {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final EcKeyService ecKeyService;

    public CardService(
            JdbcClient jdbc,
            NamedParameterJdbcTemplate namedJdbc,
            EcKeyService ecKeyService
    ) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        this.ecKeyService = ecKeyService;
    }

    @Transactional
    public CardResponse issueCard(IssueCardRequest request, UUID adminId) {
        EcKeyService.ParsedPublicKey parsedKey;
        try {
            parsedKey = ecKeyService.parseSpkiPem(request.publicKeyPem());
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalidInput(ex.getMessage());
        }

        Integer duplicateCount = jdbc.sql("""
                SELECT COUNT(*)
                FROM cards
                WHERE card_id = :cardId OR key_fingerprint = :fingerprint
                """)
                .param("cardId", request.cardId())
                .param("fingerprint", parsedKey.fingerprint())
                .query(Integer.class)
                .single();
        if (duplicateCount > 0) {
            throw ApiException.conflict("Trung dinh danh hoac khoa cong khai da duoc cap.");
        }

        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);

        try {
            jdbc.sql("""
                    INSERT INTO cards (
                        card_id, algorithm, public_key_spki, key_fingerprint,
                        status, issued_by, issued_at, status_changed_at, last_unblock_seq
                    ) VALUES (
                        :cardId, :algorithm, :spki, :fingerprint,
                        'ACTIVE', :issuedBy, :issuedAt, :statusChangedAt, 0
                    )
                    """)
                    .param("cardId", request.cardId())
                    .param("algorithm", request.algorithm())
                    .param("spki", parsedKey.spkiDer())
                    .param("fingerprint", parsedKey.fingerprint())
                    .param("issuedBy", adminId)
                    .param("issuedAt", ts)
                    .param("statusChangedAt", ts)
                    .update();
        } catch (DuplicateKeyException ex) {
            throw ApiException.conflict("Trung dinh danh hoac khoa cong khai da duoc cap.");
        }

        jdbc.sql("""
                INSERT INTO admin_actions (action_id, admin_id, card_id, action, before_status, after_status, created_at)
                VALUES (:actionId, :adminId, :cardId, 'ISSUE_CARD', NULL, 'ACTIVE', :createdAt)
                """)
                .param("actionId", UUID.randomUUID())
                .param("adminId", adminId)
                .param("cardId", request.cardId())
                .param("createdAt", ts)
                .update();

        return new CardResponse(request.cardId(), request.algorithm(), "ACTIVE", now, false);
    }

    @Transactional(readOnly = true)
    public CardPageResponse listCards(String cardId, String status, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource params = new MapSqlParameterSource();

        if (cardId != null && !cardId.isBlank()) {
            where.append(" AND card_id = :cardId");
            params.addValue("cardId", cardId);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND status = :status");
            params.addValue("status", status);
        }

        Long total = namedJdbc.queryForObject(
                "SELECT COUNT(*) FROM cards" + where,
                params,
                Long.class
        );

        params.addValue("limit", size);
        params.addValue("offset", (long) (page - 1) * size);

        List<CardResponse> items = namedJdbc.query(
                "SELECT card_id, algorithm, status, issued_at, pin_blocked FROM cards"
                        + where
                        + " ORDER BY card_id ASC LIMIT :limit OFFSET :offset",
                params,
                (rs, rowNum) -> new CardResponse(
                        rs.getString("card_id"),
                        rs.getString("algorithm"),
                        rs.getString("status"),
                        rs.getTimestamp("issued_at").toInstant(),
                        rs.getBoolean("pin_blocked")
                )
        );

        return new CardPageResponse(items, page, size, total == null ? 0L : total);
    }

    @Transactional
    public CardResponse setStatus(String cardId, String newStatus, UUID adminId) {
        var cardOpt = jdbc.sql("""
                SELECT card_id, algorithm, status, issued_at, pin_blocked
                FROM cards
                WHERE card_id = :cardId
                FOR UPDATE
                """)
                .param("cardId", cardId)
                .query((rs, rowNum) -> new CardResponse(
                        rs.getString("card_id"),
                        rs.getString("algorithm"),
                        rs.getString("status"),
                        rs.getTimestamp("issued_at").toInstant(),
                        rs.getBoolean("pin_blocked")
                ))
                .optional();

        if (cardOpt.isEmpty()) {
            throw ApiException.notFound("Khong tim thay doi tuong.");
        }

        CardResponse existing = cardOpt.get();
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);

        jdbc.sql("""
                UPDATE cards
                SET status = :status, status_changed_at = :changedAt
                WHERE card_id = :cardId
                """)
                .param("status", newStatus)
                .param("changedAt", ts)
                .param("cardId", cardId)
                .update();

        String action = "LOCKED".equals(newStatus) ? "LOCK_CARD" : "UNLOCK_CARD";
        jdbc.sql("""
                INSERT INTO admin_actions (action_id, admin_id, card_id, action, before_status, after_status, created_at)
                VALUES (:actionId, :adminId, :cardId, :action, :beforeStatus, :afterStatus, :createdAt)
                """)
                .param("actionId", UUID.randomUUID())
                .param("adminId", adminId)
                .param("cardId", cardId)
                .param("action", action)
                .param("beforeStatus", existing.status())
                .param("afterStatus", newStatus)
                .param("createdAt", ts)
                .update();

        return new CardResponse(existing.cardId(), existing.algorithm(), newStatus, existing.issuedAt(), existing.pinBlocked());
    }
}
