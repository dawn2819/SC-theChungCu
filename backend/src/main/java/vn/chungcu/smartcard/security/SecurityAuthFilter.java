package vn.chungcu.smartcard.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import vn.chungcu.smartcard.crypto.CryptoUtil;

@Component
public class SecurityAuthFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String GATE_KEY_HEADER = "X-Gate-Key";

    private final JdbcClient jdbc;

    public SecurityAuthFilter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if ("/api/v1/auth/login".equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean gateEndpoint = isGateEndpoint(path);
        String authHeader = request.getHeader("Authorization");
        String gateKey = request.getHeader(GATE_KEY_HEADER);

        Optional<UsernamePasswordAuthenticationToken> auth = gateEndpoint
                ? authenticateGateFirst(gateKey, authHeader)
                : authenticateAdminFirst(authHeader, gateKey);

        auth.ifPresent(token -> SecurityContextHolder.getContext().setAuthentication(token));
        filterChain.doFilter(request, response);
    }

    private static boolean isGateEndpoint(String path) {
        return "/api/v1/access/challenges".equals(path)
                || "/api/v1/access/verify".equals(path)
                || "/api/v1/access/events/sync".equals(path)
                || path.startsWith("/api/v1/gate/");
    }

    private Optional<UsernamePasswordAuthenticationToken> authenticateGateFirst(String gateKey, String authHeader) {
        if (gateKey != null && !gateKey.isBlank()) {
            return authenticateGate(gateKey);
        }
        if (hasBearer(authHeader)) {
            return authenticateAdmin(extractBearer(authHeader));
        }
        return Optional.empty();
    }

    private Optional<UsernamePasswordAuthenticationToken> authenticateAdminFirst(String authHeader, String gateKey) {
        if (hasBearer(authHeader)) {
            return authenticateAdmin(extractBearer(authHeader));
        }
        if (gateKey != null && !gateKey.isBlank()) {
            return authenticateGate(gateKey);
        }
        return Optional.empty();
    }

    private static boolean hasBearer(String authHeader) {
        return authHeader != null && authHeader.startsWith(BEARER_PREFIX) && authHeader.length() > BEARER_PREFIX.length();
    }

    private static String extractBearer(String authHeader) {
        return authHeader.substring(BEARER_PREFIX.length()).trim();
    }

    private Optional<UsernamePasswordAuthenticationToken> authenticateAdmin(String rawToken) {
        if (rawToken.isEmpty()) {
            return Optional.empty();
        }
        byte[] tokenHash = CryptoUtil.sha256Utf8(rawToken);
        return jdbc.sql("""
                SELECT a.admin_id, a.username
                FROM admin_sessions s
                JOIN admins a ON a.admin_id = s.admin_id
                WHERE s.token_hash = :tokenHash
                  AND s.revoked_at IS NULL
                  AND s.expires_at > :now
                  AND a.enabled = TRUE
                """)
                .param("tokenHash", tokenHash)
                .param("now", Timestamp.from(Instant.now()))
                .query((rs, rowNum) -> new AuthPrincipal.AdminPrincipal(
                        rs.getObject("admin_id", UUID.class),
                        rs.getString("username")
                ))
                .optional()
                .map(principal -> new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                ));
    }

    private Optional<UsernamePasswordAuthenticationToken> authenticateGate(String rawGateKey) {
        byte[] keyHash = CryptoUtil.sha256Utf8(rawGateKey);
        return jdbc.sql("""
                SELECT gate_id
                FROM gates
                WHERE api_key_hash = :keyHash
                  AND enabled = TRUE
                """)
                .param("keyHash", keyHash)
                .query(String.class)
                .optional()
                .map(gateId -> new UsernamePasswordAuthenticationToken(
                        new AuthPrincipal.GatePrincipal(gateId),
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_GATE"))
                ));
    }
}
