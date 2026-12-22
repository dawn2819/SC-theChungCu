package vn.chungcu.smartcard.service;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.chungcu.smartcard.api.dto.AccessDtos.ChallengeResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.DecisionResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.EventPageResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.EventResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.OfflineSyncRequest;
import vn.chungcu.smartcard.api.dto.AccessDtos.StartChallengeRequest;
import vn.chungcu.smartcard.api.dto.AccessDtos.SyncReceiptResponse;
import vn.chungcu.smartcard.api.dto.AccessDtos.VerifyRequest;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.config.AppProperties;
import vn.chungcu.smartcard.crypto.CryptoUtil;
import vn.chungcu.smartcard.crypto.EcKeyService;

@Service
public class AccessService {

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final TransactionTemplate txTemplate;
    private final EcKeyService ecKeyService;
    private final AppProperties properties;

    public AccessService(
            JdbcClient jdbc,
            NamedParameterJdbcTemplate namedJdbc,
            TransactionTemplate txTemplate,
            EcKeyService ecKeyService,
            AppProperties properties
    ) {
        this.jdbc = jdbc;
        this.namedJdbc = namedJdbc;
        this.txTemplate = txTemplate;
        this.ecKeyService = ecKeyService;
        this.properties = properties;
    }

    public ChallengeResponse startSwipe(String gateId, StartChallengeRequest request) {
        UUID eventId = UUID.fromString(request.eventId());
        byte[] requestHash = CryptoUtil.canonicalRequestHash(
                "START_CHALLENGE",
                gateId,
                eventId,
                request.cardId(),
                request.direction()
        );

        TxOutcome<ChallengeResponse> outcome = txTemplate.execute(status -> {
            acquireEventLock(eventId);
            Instant now = Instant.now();

            if (findAccessEvent(eventId).isPresent()) {
                return TxOutcome.fail(ApiException.conflict("Luot quet da duoc chot."));
            }

            var existingChallengeOpt = findChallengeByEventForUpdate(eventId);
            if (existingChallengeOpt.isPresent()) {
                ChallengeRow existing = existingChallengeOpt.get();
                if (!existing.cardId().equals(request.cardId())
                        || !existing.gateId().equals(gateId)
                        || !existing.direction().equals(request.direction())
                        || existing.usedAt() != null) {
                    return TxOutcome.fail(ApiException.conflict("Trung ma luot hoac xung dot ngu canh."));
                }

                if (!existing.expiresAt().isAfter(now)) {
                    markChallengeUsed(existing.challengeId(), now);
                    insertAccessEvent(
                            eventId,
                            existing.cardId(),
                            gateId,
                            existing.direction(),
                            existing.challengeId(),
                            now,
                            now,
                            "SERVER",
                            "DENY",
                            "CHALLENGE_EXPIRED",
                            requestHash
                    );
                    return TxOutcome.fail(ApiException.conflict("Thu thach da het han."));
                }

                String nonceB64Url = CryptoUtil.encodeBase64UrlNoPad(existing.nonce());
                String payload = buildSwipePayload(
                        existing.challengeId(),
                        nonceB64Url,
                        existing.cardId(),
                        gateId,
                        existing.direction()
                );
                return TxOutcome.ok(new ChallengeResponse(
                        eventId,
                        existing.cardId(),
                        existing.direction(),
                        gateId,
                        existing.challengeId(),
                        nonceB64Url,
                        existing.expiresAt(),
                        payload
                ));
            }

            var cardStatusOpt = jdbc.sql("SELECT status FROM cards WHERE card_id = :cardId")
                    .param("cardId", request.cardId())
                    .query(String.class)
                    .optional();

            if (cardStatusOpt.isEmpty()) {
                insertAccessEvent(
                        eventId,
                        request.cardId(),
                        gateId,
                        request.direction(),
                        null,
                        now,
                        now,
                        "SERVER",
                        "DENY",
                        "UNKNOWN_CARD",
                        requestHash
                );
                return TxOutcome.fail(new ApiException(HttpStatus.FORBIDDEN, "UNKNOWN_CARD", "The chua cap."));
            }

            if (!"ACTIVE".equals(cardStatusOpt.get())) {
                insertAccessEvent(
                        eventId,
                        request.cardId(),
                        gateId,
                        request.direction(),
                        null,
                        now,
                        now,
                        "SERVER",
                        "DENY",
                        "CARD_LOCKED",
                        requestHash
                );
                return TxOutcome.fail(new ApiException(HttpStatus.FORBIDDEN, "CARD_LOCKED", "The dang khoa."));
            }

            UUID challengeId = UUID.randomUUID();
            byte[] nonce = CryptoUtil.randomBytes(32);
            String nonceB64Url = CryptoUtil.encodeBase64UrlNoPad(nonce);
            Instant expiresAt = now.plusSeconds(properties.challengeTtlSeconds());
            String payload = buildSwipePayload(
                    challengeId,
                    nonceB64Url,
                    request.cardId(),
                    gateId,
                    request.direction()
            );

            jdbc.sql("""
                    INSERT INTO challenges (
                        challenge_id, event_id, card_id, gate_id, direction, nonce, issued_at, expires_at
                    ) VALUES (
                        :challengeId, :eventId, :cardId, :gateId, :direction, :nonce, :issuedAt, :expiresAt
                    )
                    """)
                    .param("challengeId", challengeId)
                    .param("eventId", eventId)
                    .param("cardId", request.cardId())
                    .param("gateId", gateId)
                    .param("direction", request.direction())
                    .param("nonce", nonce)
                    .param("issuedAt", Timestamp.from(now))
                    .param("expiresAt", Timestamp.from(expiresAt))
                    .update();

            return TxOutcome.ok(new ChallengeResponse(
                    eventId,
                    request.cardId(),
                    request.direction(),
                    gateId,
                    challengeId,
                    nonceB64Url,
                    expiresAt,
                    payload
            ));
        });

        return outcome.unwrap();
    }

    public DecisionResponse verifySwipe(String gateId, VerifyRequest request) {
        UUID eventId = UUID.fromString(request.eventId());
        UUID challengeId = UUID.fromString(request.challengeId());
        byte[] signatureBytes;
        try {
            signatureBytes = CryptoUtil.decodeBase64Strict(request.signature());
        } catch (IllegalArgumentException ex) {
            throw ApiException.invalidInput("Chu ky Base64 khong hop le.");
        }

        byte[] requestHash = CryptoUtil.canonicalRequestHash(
                "VERIFY",
                gateId,
                eventId,
                challengeId,
                signatureBytes
        );

        TxOutcome<DecisionResponse> outcome = txTemplate.execute(status -> {
            acquireEventLock(eventId);
            Instant now = Instant.now();

            var existingEventOpt = findAccessEvent(eventId);
            if (existingEventOpt.isPresent()) {
                AccessEventRow existing = existingEventOpt.get();
                if (!existing.gateId().equals(gateId)) {
                    return TxOutcome.fail(ApiException.forbidden("Tu choi quyen truy cap."));
                }
                if (Arrays.equals(existing.requestHash(), requestHash)) {
                    return TxOutcome.ok(new DecisionResponse(
                            eventId,
                            existing.result(),
                            existing.reasonCode(),
                            true,
                            false
                    ));
                }
                return TxOutcome.fail(ApiException.conflict("Trung dinh danh hoac trang thai xung dot."));
            }

            var challengeOpt = findChallengeByIdForUpdate(challengeId);
            if (challengeOpt.isEmpty()) {
                return TxOutcome.fail(ApiException.notFound("Khong tim thay doi tuong."));
            }

            ChallengeRow challenge = challengeOpt.get();
            if (!challenge.gateId().equals(gateId)) {
                return TxOutcome.fail(ApiException.forbidden("Tu choi quyen truy cap."));
            }

            if (!challenge.eventId().equals(eventId)) {
                insertAccessEvent(
                        eventId,
                        challenge.cardId(),
                        gateId,
                        challenge.direction(),
                        null,
                        now,
                        now,
                        "SERVER",
                        "DENY",
                        "CHALLENGE_MISMATCH",
                        requestHash
                );
                return TxOutcome.ok(new DecisionResponse(eventId, "DENY", "CHALLENGE_MISMATCH", false, false));
            }

            if (challenge.usedAt() != null) {
                return TxOutcome.fail(ApiException.conflict("Thu thach da duoc su dung."));
            }

            CardLockRow card = jdbc.sql("""
                    SELECT status, public_key_spki
                    FROM cards
                    WHERE card_id = :cardId
                    FOR UPDATE
                    """)
                    .param("cardId", challenge.cardId())
                    .query((rs, rowNum) -> new CardLockRow(
                            rs.getString("status"),
                            rs.getBytes("public_key_spki")
                    ))
                    .single();

            String result;
            String reasonCode;
            if (!challenge.expiresAt().isAfter(now)) {
                result = "DENY";
                reasonCode = "CHALLENGE_EXPIRED";
            } else if (!"ACTIVE".equals(card.status())) {
                result = "DENY";
                reasonCode = "CARD_LOCKED";
            } else {
                String payload = buildSwipePayload(
                        challenge.challengeId(),
                        CryptoUtil.encodeBase64UrlNoPad(challenge.nonce()),
                        challenge.cardId(),
                        challenge.gateId(),
                        challenge.direction()
                );
                boolean validSig = ecKeyService.verifyDerSignature(card.publicKeySpki(), payload, signatureBytes);
                if (validSig) {
                    result = "ALLOW";
                    reasonCode = "GRANTED";
                } else {
                    result = "DENY";
                    reasonCode = "SIGNATURE_INVALID";
                }
            }

            markChallengeUsed(challenge.challengeId(), now);
            if ("ALLOW".equals(result)) {
                // Thẻ chỉ ký sau khi PIN đúng, nên PIN chắc chắn không còn bị khóa.
                recordPinState(challenge.cardId(), false, now);
            }
            insertAccessEvent(
                    eventId,
                    challenge.cardId(),
                    gateId,
                    challenge.direction(),
                    challenge.challengeId(),
                    now,
                    now,
                    "SERVER",
                    result,
                    reasonCode,
                    requestHash
            );

            return TxOutcome.ok(new DecisionResponse(
                    eventId,
                    result,
                    reasonCode,
                    false,
                    "ALLOW".equals(result)
            ));
        });

        return outcome.unwrap();
    }

    public SyncReceiptResponse syncEvent(String gateId, OfflineSyncRequest request) {
        if (request.direction() == null && !isPinFailure(request.reasonCode())) {
            throw ApiException.invalidInput("Chi lan nhap sai PIN tai tram moi duoc bo trong chieu ra/vao.");
        }
        UUID eventId = UUID.fromString(request.eventId());
        byte[] requestHash = CryptoUtil.canonicalRequestHash(
                "SYNC",
                gateId,
                eventId,
                request.cardId(),
                request.direction(),
                request.occurredAt(),
                request.reasonCode()
        );

        TxOutcome<SyncReceiptResponse> outcome = txTemplate.execute(status -> {
            acquireEventLock(eventId);
            Instant now = Instant.now();

            var existingEventOpt = findAccessEvent(eventId);
            if (existingEventOpt.isPresent()) {
                AccessEventRow existing = existingEventOpt.get();
                if (!existing.gateId().equals(gateId)) {
                    return TxOutcome.fail(ApiException.forbidden("Tu choi quyen truy cap."));
                }
                if (Arrays.equals(existing.requestHash(), requestHash)) {
                    return TxOutcome.ok(new SyncReceiptResponse(eventId, true, false));
                }
                return TxOutcome.fail(ApiException.conflict("Trung dinh danh hoac trang thai xung dot."));
            }

            UUID linkedChallengeId = null;
            var challengeOpt = findChallengeByEventForUpdate(eventId);
            if (challengeOpt.isPresent()) {
                ChallengeRow challenge = challengeOpt.get();
                if (!challenge.gateId().equals(gateId)) {
                    return TxOutcome.fail(ApiException.forbidden("Tu choi quyen truy cap."));
                }
                if (!challenge.cardId().equals(request.cardId())
                        || !challenge.direction().equals(request.direction())
                        || challenge.usedAt() != null) {
                    return TxOutcome.fail(ApiException.conflict("Trung dinh danh hoac trang thai xung dot."));
                }
                markChallengeUsed(challenge.challengeId(), now);
                linkedChallengeId = challenge.challengeId();
            }

            insertAccessEvent(
                    eventId,
                    request.cardId(),
                    gateId,
                    request.direction(),
                    linkedChallengeId,
                    request.occurredAt(),
                    now,
                    "GATE",
                    "DENY",
                    request.reasonCode(),
                    requestHash
            );
            if ("PIN_BLOCKED".equals(request.reasonCode())) {
                recordPinState(request.cardId(), true, request.occurredAt());
            }

            return TxOutcome.ok(new SyncReceiptResponse(eventId, false, false));
        });

        return outcome.unwrap();
    }

    @Transactional(readOnly = true)
    public EventPageResponse listEvents(
            String cardId,
            String gateId,
            String direction,
            String result,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        MapSqlParameterSource params = new MapSqlParameterSource();

        if (cardId != null && !cardId.isBlank()) {
            where.append(" AND presented_card_id = :cardId");
            params.addValue("cardId", cardId);
        }
        if (gateId != null && !gateId.isBlank()) {
            where.append(" AND gate_id = :gateId");
            params.addValue("gateId", gateId);
        }
        if (direction != null && !direction.isBlank()) {
            where.append(" AND direction = :direction");
            params.addValue("direction", direction);
        }
        if (result != null && !result.isBlank()) {
            where.append(" AND result = :result");
            params.addValue("result", result);
        }
        if (from != null) {
            where.append(" AND occurred_at >= :from");
            params.addValue("from", Timestamp.from(from));
        }
        if (to != null) {
            where.append(" AND occurred_at < :to");
            params.addValue("to", Timestamp.from(to));
        }

        Long total = namedJdbc.queryForObject(
                "SELECT COUNT(*) FROM access_events" + where,
                params,
                Long.class
        );

        params.addValue("limit", size);
        params.addValue("offset", (long) (page - 1) * size);

        List<EventResponse> items = namedJdbc.query(
                """
                SELECT event_id, presented_card_id, direction, gate_id, occurred_at,
                       received_at, source, result, reason_code,
                       (SELECT c.room FROM cards c WHERE c.card_id = access_events.presented_card_id) AS room,
                       (SELECT c.member_no FROM cards c WHERE c.card_id = access_events.presented_card_id) AS member_no,
                       (SELECT c.resident_name FROM cards c WHERE c.card_id = access_events.presented_card_id) AS resident_name
                FROM access_events
                """ + where + " ORDER BY occurred_at DESC, event_id DESC LIMIT :limit OFFSET :offset",
                params,
                (rs, rowNum) -> new EventResponse(
                        rs.getObject("event_id", UUID.class),
                        rs.getString("presented_card_id"),
                        rs.getString("direction"),
                        rs.getString("gate_id"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getTimestamp("received_at").toInstant(),
                        rs.getString("source"),
                        rs.getString("result"),
                        rs.getString("reason_code"),
                        rs.getString("room"),
                        rs.getObject("member_no", Integer.class),
                        rs.getString("resident_name")
                )
        );

        return new EventPageResponse(items, page, size, total == null ? 0L : total);
    }

    public static String buildSwipePayload(
            UUID challengeId,
            String nonceB64Url,
            String cardId,
            String gateId,
            String direction
    ) {
        return "SC1|" + challengeId + "|" + nonceB64Url + "|" + cardId + "|" + gateId + "|" + direction;
    }

    private static boolean isPinFailure(String reasonCode) {
        return "PIN_INVALID".equals(reasonCode) || "PIN_BLOCKED".equals(reasonCode);
    }

    /**
     * Ghi trạng thái khóa PIN của thẻ. Sự kiện đồng bộ trễ (xảy ra trước lần đổi trạng thái gần nhất)
     * không được ghi đè trạng thái mới hơn.
     */
    private void recordPinState(String cardId, boolean blocked, Instant observedAt) {
        jdbc.sql("""
                UPDATE cards
                SET pin_blocked = :blocked, pin_state_changed_at = :observedAt
                WHERE card_id = :cardId
                  AND (pin_state_changed_at IS NULL OR pin_state_changed_at <= :observedAt)
                """)
                .param("blocked", blocked)
                .param("observedAt", Timestamp.from(observedAt))
                .param("cardId", cardId)
                .update();
    }

    private void acquireEventLock(UUID eventId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(:key)")
                .param("key", CryptoUtil.advisoryLockKey(eventId))
                .query((rs, rowNum) -> 1)
                .single();
    }

    private java.util.Optional<AccessEventRow> findAccessEvent(UUID eventId) {
        return jdbc.sql("""
                SELECT event_id, gate_id, result, reason_code, request_hash
                FROM access_events
                WHERE event_id = :eventId
                """)
                .param("eventId", eventId)
                .query((rs, rowNum) -> new AccessEventRow(
                        rs.getObject("event_id", UUID.class),
                        rs.getString("gate_id"),
                        rs.getString("result"),
                        rs.getString("reason_code"),
                        rs.getBytes("request_hash")
                ))
                .optional();
    }

    private java.util.Optional<ChallengeRow> findChallengeByEventForUpdate(UUID eventId) {
        return jdbc.sql("""
                SELECT challenge_id, event_id, card_id, gate_id, direction, nonce, issued_at, expires_at, used_at
                FROM challenges
                WHERE event_id = :eventId
                FOR UPDATE
                """)
                .param("eventId", eventId)
                .query((rs, rowNum) -> mapChallenge(rs))
                .optional();
    }

    private java.util.Optional<ChallengeRow> findChallengeByIdForUpdate(UUID challengeId) {
        return jdbc.sql("""
                SELECT challenge_id, event_id, card_id, gate_id, direction, nonce, issued_at, expires_at, used_at
                FROM challenges
                WHERE challenge_id = :challengeId
                FOR UPDATE
                """)
                .param("challengeId", challengeId)
                .query((rs, rowNum) -> mapChallenge(rs))
                .optional();
    }

    private static ChallengeRow mapChallenge(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp usedTs = rs.getTimestamp("used_at");
        return new ChallengeRow(
                rs.getObject("challenge_id", UUID.class),
                rs.getObject("event_id", UUID.class),
                rs.getString("card_id"),
                rs.getString("gate_id"),
                rs.getString("direction"),
                rs.getBytes("nonce"),
                rs.getTimestamp("issued_at").toInstant(),
                rs.getTimestamp("expires_at").toInstant(),
                usedTs == null ? null : usedTs.toInstant()
        );
    }

    private void markChallengeUsed(UUID challengeId, Instant now) {
        jdbc.sql("UPDATE challenges SET used_at = :now WHERE challenge_id = :challengeId")
                .param("now", Timestamp.from(now))
                .param("challengeId", challengeId)
                .update();
    }

    private void insertAccessEvent(
            UUID eventId,
            String presentedCardId,
            String gateId,
            String direction,
            UUID challengeId,
            Instant occurredAt,
            Instant receivedAt,
            String source,
            String result,
            String reasonCode,
            byte[] requestHash
    ) {
        jdbc.sql("""
                INSERT INTO access_events (
                    event_id, presented_card_id, gate_id, direction, challenge_id,
                    occurred_at, received_at, source, result, reason_code, request_hash
                ) VALUES (
                    :eventId, :cardId, :gateId, :direction, :challengeId,
                    :occurredAt, :receivedAt, :source, :result, :reasonCode, :requestHash
                )
                """)
                .param("eventId", eventId)
                .param("cardId", presentedCardId)
                .param("gateId", gateId)
                .param("direction", direction)
                .param("challengeId", challengeId, Types.OTHER)
                .param("occurredAt", Timestamp.from(occurredAt))
                .param("receivedAt", Timestamp.from(receivedAt))
                .param("source", source)
                .param("result", result)
                .param("reasonCode", reasonCode)
                .param("requestHash", requestHash)
                .update();
    }

    private record AccessEventRow(
            UUID eventId,
            String gateId,
            String result,
            String reasonCode,
            byte[] requestHash
    ) {}

    private record ChallengeRow(
            UUID challengeId,
            UUID eventId,
            String cardId,
            String gateId,
            String direction,
            byte[] nonce,
            Instant issuedAt,
            Instant expiresAt,
            Instant usedAt
    ) {}

    private record CardLockRow(String status, byte[] publicKeySpki) {}

    private record TxOutcome<T>(T value, ApiException error) {
        static <T> TxOutcome<T> ok(T value) {
            return new TxOutcome<>(value, null);
        }

        static <T> TxOutcome<T> fail(ApiException error) {
            return new TxOutcome<>(null, error);
        }

        T unwrap() {
            if (error != null) {
                throw error;
            }
            return value;
        }
    }
}
