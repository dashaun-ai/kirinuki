package ai.dashaun.kirinuki.config;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties(prefix = "kirinuki.storage")
public record KirinukiStorageProperties(
        @DefaultValue("./storage") Path root,
        @DefaultValue("2GB") DataSize warningFreeSpace,
        @DefaultValue("1GB") DataSize criticalFreeSpace,
        @DefaultValue("1h") Duration cleanupInterval,
        @DefaultValue("1m") Duration cleanupInitialDelay,
        @DefaultValue("24h") Duration temporaryMaxAge,
        @DefaultValue("7d") Duration orphanMaxAge,
        @DefaultValue("true") boolean cleanupEnabled) {

    @ConstructorBinding
    public KirinukiStorageProperties {
    }

    public KirinukiStorageProperties(Path root) {
        this(root, DataSize.ofGigabytes(2), DataSize.ofGigabytes(1), Duration.ofHours(1), Duration.ofMinutes(1),
                Duration.ofHours(24), Duration.ofDays(7), true);
    }
}
