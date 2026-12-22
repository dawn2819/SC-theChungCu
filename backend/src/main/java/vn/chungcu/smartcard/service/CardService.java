package vn.chungcu.smartcard.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.api.dto.CardDtos.CardPageResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.CardResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.HeadApproval;
import vn.chungcu.smartcard.api.dto.CardDtos.HouseholdChallengeRequest;
import vn.chungcu.smartcard.api.dto.CardDtos.HouseholdChallengeResponse;
import vn.chungcu.smartcard.api.dto.CardDtos.IssueCardRequest;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.crypto.EcKeyService;

@Service
public class CardService {

    private static final String SELECT_CARD =
            "SELECT card_id, algorithm, status, issued_at, pin_blocked, floor, room, member_no, household_head, resident_name FROM cards";
    /** Tên "cổng" trong thông điệp chủ hộ ký; không cổng thật nào dùng mã này. */
    private static final String HOUSEHOLD_SCOPE = "HOUSEHOLD";
    private static final Duration APPROVAL_TTL = Duration.ofMinutes(5);

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final EcKeyService ecKeyService;
    private final SecureRandom random = new SecureRandom();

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
        if (!parsedKey.algorithm().equals(request.algorithm())) {
            throw ApiException.invalidInput("Thuật toán " + request.algorithm() + " không khớp với khóa "
                    + parsedKey.algorithm() + ".");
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

        if ((request.floor() == null) != (request.roomNo() == null)) {
            throw ApiException.invalidInput("floor va roomNo phai di cung nhau.");
        }
        String room = request.floor() == null ? null : "%d%02d".formatted(request.floor(), request.roomNo());
        Integer memberNo = null;
        boolean head = false;
        if (room != null) {
            // Khóa theo phòng để hai quầy cấp cùng lúc không trùng số thứ tự hay có hai chủ hộ.
            jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:room))").param("room", room).query().listOfRows();
            memberNo = jdbc.sql("SELECT COALESCE(MAX(member_no), 0) + 1 FROM cards WHERE room = :room")
                    .param("room", room).query(Integer.class).single();
            var currentHead = jdbc.sql(SELECT_CARD + " WHERE room = :room AND household_head")
                    .param("room", room).query(CardService::mapCard).optional();
            head = currentHead.isEmpty();
            // Chủ hộ còn dùng được thẻ thì phải duyệt; chủ hộ mất thẻ (đã khóa) thì ban quản lý cấp được.
            if (currentHead.isPresent() && "ACTIVE".equals(currentHead.get().status())) {
                consumeApproval(request.approval(), currentHead.get().cardId(), "ADD_MEMBER", null);
            }
        }

        try {
            jdbc.sql("""
                    INSERT INTO cards (
                        card_id, algorithm, public_key_spki, key_fingerprint,
                        status, issued_by, issued_at, status_changed_at, last_unblock_seq,
                        floor, room, member_no, household_head, resident_name
                    ) VALUES (
                        :cardId, :algorithm, :spki, :fingerprint,
                        'ACTIVE', :issuedBy, :issuedAt, :statusChangedAt, 0,
                        :floor, :room, :memberNo, :head, :residentName
                    )
                    """)
                    .param("cardId", request.cardId())
                    .param("algorithm", request.algorithm())
                    .param("spki", parsedKey.spkiDer())
                    .param("fingerprint", parsedKey.fingerprint())
                    .param("issuedBy", adminId)
                    .param("issuedAt", ts)
                    .param("statusChangedAt", ts)
                    .param("floor", request.floor())
                    .param("room", room)
                    .param("memberNo", memberNo)
                    .param("head", head)
                    .param("residentName", blankToNull(request.residentName()))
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

        return new CardResponse(request.cardId(), request.algorithm(), "ACTIVE", now, false,
                request.floor(), room, memberNo, head, blankToNull(request.residentName()));
    }

    @Transactional(readOnly = true)
    public CardPageResponse listCards(
            String cardId, String status, String q, Boolean pinBlocked,
            Integer floor, String room, int page, int size) {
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

        if (q != null && !q.isBlank()) {
            // Tìm theo một phần mã thẻ; không để % và _ thành ký tự đại diện.
            where.append(" AND (card_id ILIKE :q OR resident_name ILIKE :q)");
            String literal = q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            params.addValue("q", "%" + literal + "%");
        }
        if (floor != null) {
            where.append(" AND floor = :floor");
            params.addValue("floor", floor);
        }
        if (room != null && !room.isBlank()) {
            where.append(" AND room = :room");
            params.addValue("room", room);
        }
        if (pinBlocked != null) {
            where.append(" AND pin_blocked = :pinBlocked");
            params.addValue("pinBlocked", pinBlocked);
        }

        Long total = namedJdbc.queryForObject(
                "SELECT COUNT(*) FROM cards" + where,
                params,
                Long.class
        );

        params.addValue("limit", size);
        params.addValue("offset", (long) (page - 1) * size);

        List<CardResponse> items = namedJdbc.query(
                SELECT_CARD + where + " ORDER BY floor NULLS LAST, room, member_no, card_id LIMIT :limit OFFSET :offset",
                params,
                CardService::mapCard
        );

        return new CardPageResponse(items, page, size, total == null ? 0L : total);
    }

    @Transactional
    public CardResponse setStatus(String cardId, String newStatus, UUID adminId) {
        var cardOpt = jdbc.sql(SELECT_CARD + " WHERE card_id = :cardId FOR UPDATE")
                .param("cardId", cardId)
                .query(CardService::mapCard)
                .optional();

        if (cardOpt.isEmpty()) {
            throw ApiException.notFound("Khong tim thay doi tuong.");
        }

        CardResponse existing = cardOpt.get();
        if ("CANCELLED".equals(existing.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "CARD_CANCELLED", "The da huy vinh vien.");
        }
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

        String action = switch (newStatus) {
            case "LOCKED" -> "LOCK_CARD";
            case "CANCELLED" -> "CANCEL_CARD";
            default -> "UNLOCK_CARD";
        };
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

        return new CardResponse(existing.cardId(), existing.algorithm(), newStatus, existing.issuedAt(),
                existing.pinBlocked(), existing.floor(), existing.room(), existing.memberNo(), existing.householdHead(),
                existing.residentName());
    }

    @Transactional
    public HouseholdChallengeResponse startHouseholdChallenge(HouseholdChallengeRequest request) {
        CardResponse head = find(request.headCardId());
        if (!head.householdHead() || !"ACTIVE".equals(head.status())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_HOUSEHOLD_HEAD", "The khong phai chu ho dang hoat dong.");
        }
        boolean lock = "LOCK_MEMBER".equals(request.action());
        if (lock) {
            CardResponse target = request.targetCardId() == null ? null : find(request.targetCardId());
            if (target == null || target.householdHead() || !head.room().equals(target.room())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "NOT_SAME_HOUSEHOLD", "The can khoa khong thuoc ho nay.");
            }
        }
        UUID challengeId = UUID.randomUUID();
        byte[] nonce = new byte[32];
        random.nextBytes(nonce);
        String payload = AccessService.buildSwipePayload(challengeId,
                Base64.getUrlEncoder().withoutPadding().encodeToString(nonce),
                head.cardId(), HOUSEHOLD_SCOPE, "IN");
        Instant expiresAt = Instant.now().plus(APPROVAL_TTL);
        jdbc.sql("""
                INSERT INTO household_challenges (challenge_id, head_card_id, action, target_card_id, payload, expires_at)
                VALUES (:id, :head, :action, :target, :payload, :expiresAt)
                """)
                .param("id", challengeId)
                .param("head", head.cardId())
                .param("action", request.action())
                .param("target", lock ? request.targetCardId() : null)
                .param("payload", payload)
                .param("expiresAt", Timestamp.from(expiresAt))
                .update();
        return new HouseholdChallengeResponse(challengeId, payload, expiresAt);
    }

    @Transactional
    public CardResponse lockByHead(String cardId, HeadApproval approval, UUID adminId) {
        CardResponse target = find(cardId);
        String headCardId = jdbc.sql("SELECT card_id FROM cards WHERE room = :room AND household_head AND status = 'ACTIVE'")
                .param("room", target.room())
                .query(String.class)
                .optional()
                .orElseThrow(() -> new ApiException(
                        HttpStatus.FORBIDDEN, "NOT_HOUSEHOLD_HEAD", "Ho nay khong co chu ho dang hoat dong."));
        consumeApproval(approval, headCardId, "LOCK_MEMBER", cardId);
        return setStatus(cardId, "LOCKED", adminId);
    }

    @Transactional
    public CardResponse setResidentName(String cardId, String residentName) {
        jdbc.sql("UPDATE cards SET resident_name = :name WHERE card_id = :cardId")
                .param("name", blankToNull(residentName))
                .param("cardId", cardId)
                .update();
        return find(cardId);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** Hủy vĩnh viễn: không mở lại được; hộ mất chủ hộ nếu đây là thẻ chủ hộ. */
    @Transactional
    public CardResponse cancel(String cardId, UUID adminId) {
        setStatus(cardId, "CANCELLED", adminId);
        jdbc.sql("UPDATE cards SET household_head = FALSE WHERE card_id = :cardId")
                .param("cardId", cardId).update();
        return find(cardId);
    }

    /** Ban quản lý chuyển quyền chủ hộ, ví dụ khi chủ hộ mất thẻ hoặc chuyển đi. */
    @Transactional
    public CardResponse makeHead(String cardId) {
        CardResponse card = find(cardId);
        if (card.room() == null || !"ACTIVE".equals(card.status())) {
            throw ApiException.conflict("Chi the dang hoat dong va thuoc mot phong moi lam chu ho duoc.");
        }
        jdbc.sql("UPDATE cards SET household_head = FALSE WHERE room = :room AND household_head")
                .param("room", card.room()).update();
        jdbc.sql("UPDATE cards SET household_head = TRUE WHERE card_id = :cardId")
                .param("cardId", cardId).update();
        return find(cardId);
    }

    /** Kiểm chữ ký của chủ hộ trên đúng thử thách, đúng việc, còn hạn và chưa dùng. */
    private void consumeApproval(HeadApproval approval, String headCardId, String action, String targetCardId) {
        ApiException denied = new ApiException(
                HttpStatus.FORBIDDEN, "HEAD_APPROVAL_REQUIRED", "Can chu ho xac nhan bang the va PIN.");
        if (approval == null) {
            throw denied;
        }
        byte[] signature;
        try {
            signature = Base64.getDecoder().decode(approval.signature());
        } catch (IllegalArgumentException ex) {
            throw denied;
        }
        UUID challengeId = UUID.fromString(approval.challengeId());
        String payload = jdbc.sql("""
                SELECT payload FROM household_challenges
                WHERE challenge_id = :id AND head_card_id = :head AND action = :action
                  AND target_card_id IS NOT DISTINCT FROM CAST(:target AS VARCHAR)
                  AND used_at IS NULL AND expires_at > :now
                FOR UPDATE
                """)
                .param("id", challengeId)
                .param("head", headCardId)
                .param("action", action)
                .param("target", targetCardId)
                .param("now", Timestamp.from(Instant.now()))
                .query(String.class)
                .optional()
                .orElseThrow(() -> denied);
        byte[] key = jdbc.sql("SELECT public_key_spki FROM cards WHERE card_id = :cardId")
                .param("cardId", headCardId)
                .query((rs, rowNum) -> rs.getBytes(1))
                .single();
        if (!ecKeyService.verifyDerSignature(key, payload, signature)) {
            throw denied;
        }
        jdbc.sql("UPDATE household_challenges SET used_at = :now WHERE challenge_id = :id")
                .param("now", Timestamp.from(Instant.now()))
                .param("id", challengeId)
                .update();
    }

    private CardResponse find(String cardId) {
        return jdbc.sql(SELECT_CARD + " WHERE card_id = :cardId")
                .param("cardId", cardId)
                .query(CardService::mapCard)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Khong tim thay doi tuong."));
    }

    private static CardResponse mapCard(ResultSet rs, int rowNum) throws SQLException {
        return new CardResponse(
                rs.getString("card_id"),
                rs.getString("algorithm"),
                rs.getString("status"),
                rs.getTimestamp("issued_at").toInstant(),
                rs.getBoolean("pin_blocked"),
                rs.getObject("floor", Integer.class),
                rs.getString("room"),
                rs.getObject("member_no", Integer.class),
                rs.getBoolean("household_head"),
                rs.getString("resident_name"));
    }
}
