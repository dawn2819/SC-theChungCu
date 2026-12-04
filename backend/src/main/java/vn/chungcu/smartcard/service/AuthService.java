package vn.chungcu.smartcard.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.chungcu.smartcard.api.dto.AuthDtos.LoginRequest;
import vn.chungcu.smartcard.api.dto.AuthDtos.SessionResponse;
import vn.chungcu.smartcard.api.exception.ApiException;
import vn.chungcu.smartcard.config.AppProperties;
import vn.chungcu.smartcard.crypto.CryptoUtil;

@Service
public class AuthService {

    private final JdbcClient jdbc;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;

    public AuthService(JdbcClient jdbc, PasswordEncoder passwordEncoder, AppProperties properties) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Transactional
    public SessionResponse login(LoginRequest request) {
        String normalized = request.username().trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw ApiException.unauthenticated("Thieu hoac sai thong tin xac thuc.");
        }

        var adminOpt = jdbc.sql("""
                SELECT admin_id, password_hash, enabled
                FROM admins
                WHERE LOWER(username) = :username
                """)
                .param("username", normalized)
                .query((rs, rowNum) -> new AdminRow(
                        rs.getObject("admin_id", UUID.class),
                        rs.getString("password_hash"),
                        rs.getBoolean("enabled")
                ))
                .optional();

        if (adminOpt.isEmpty()
                || !adminOpt.get().enabled()
                || !passwordEncoder.matches(request.password(), adminOpt.get().passwordHash())) {
            throw ApiException.unauthenticated("Thieu hoac sai thong tin xac thuc.");
        }

        String rawToken = CryptoUtil.encodeBase64UrlNoPad(CryptoUtil.randomBytes(32));
        byte[] tokenHash = CryptoUtil.sha256Utf8(rawToken);
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plus(properties.sessionTtlHours(), ChronoUnit.HOURS);

        jdbc.sql("""
                INSERT INTO admin_sessions (token_hash, admin_id, issued_at, expires_at)
                VALUES (:tokenHash, :adminId, :issuedAt, :expiresAt)
                """)
                .param("tokenHash", tokenHash)
                .param("adminId", adminOpt.get().adminId())
                .param("issuedAt", Timestamp.from(issuedAt))
                .param("expiresAt", Timestamp.from(expiresAt))
                .update();

        return new SessionResponse(rawToken, "Bearer", expiresAt);
    }

    private record AdminRow(UUID adminId, String passwordHash, boolean enabled) {}
}
