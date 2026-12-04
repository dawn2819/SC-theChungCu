package vn.chungcu.smartcard.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        long challengeTtlSeconds,
        long sessionTtlHours,
        Cors cors,
        Management management,
        DemoSeed demoSeed
) {
    public record Cors(List<String> allowedOrigins) {}

    public record Management(String privateKeyPem, boolean ephemeralDevFallback) {}

    public record DemoSeed(
            boolean enabled,
            String adminUsername,
            String adminPassword,
            String gate1Key,
            String gate2Key
    ) {}
}
