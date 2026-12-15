package ai.dashaun.kirinuki.storage;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import ai.dashaun.kirinuki.common.InsufficientStorageException;
import ai.dashaun.kirinuki.common.KirinukiException;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;

@Component
public class StorageMonitor {

    private static final Logger log = LoggerFactory.getLogger(StorageMonitor.class);

    private final Path root;
    private final long warningBytes;
    private final long criticalBytes;
    private final MeterRegistry meterRegistry;

    public StorageMonitor(KirinukiStorageProperties properties, MeterRegistry meterRegistry) {
        this.root = Objects.requireNonNull(properties.root(), "kirinuki.storage.root must be set")
                .toAbsolutePath().normalize();
        this.warningBytes = properties.warningFreeSpace().toBytes();
        this.criticalBytes = properties.criticalFreeSpace().toBytes();
        this.meterRegistry = meterRegistry;
        if (warningBytes < 0 || criticalBytes < 0 || warningBytes < criticalBytes) {
            throw new IllegalArgumentException("Storage free-space thresholds must be positive and warning must be "
                    + "greater than or equal to critical");
        }
        Gauge.builder("kirinuki.storage.bytes", this, monitor -> monitor.sample(Sample.TOTAL))
                .tag("kind", "total").baseUnit("bytes").register(meterRegistry);
        Gauge.builder("kirinuki.storage.bytes", this, monitor -> monitor.sample(Sample.USABLE))
                .tag("kind", "usable").baseUnit("bytes").register(meterRegistry);
        Gauge.builder("kirinuki.storage.bytes", this, monitor -> monitor.sample(Sample.USED))
                .tag("kind", "used").baseUnit("bytes").register(meterRegistry);
        Gauge.builder("kirinuki.storage.threshold.bytes", this, monitor -> monitor.warningBytes)
                .tag("kind", "warning").baseUnit("bytes").register(meterRegistry);
        Gauge.builder("kirinuki.storage.threshold.bytes", this, monitor -> monitor.criticalBytes)
                .tag("kind", "critical").baseUnit("bytes").register(meterRegistry);
    }

    public StorageUsage usage() {
        try {
            Files.createDirectories(root);
            FileStore store = Files.getFileStore(root);
            return new StorageUsage(store.getTotalSpace(), store.getUsableSpace());
        } catch (IOException exception) {
            throw new KirinukiException("Could not inspect storage capacity at " + root, exception);
        }
    }

    public CapacityStatus assess(StorageUsage usage) {
        if (usage.usableBytes() <= criticalBytes) {
            return CapacityStatus.CRITICAL;
        }
        if (usage.usableBytes() <= warningBytes) {
            return CapacityStatus.WARNING;
        }
        return CapacityStatus.HEALTHY;
    }

    public void requireIngestCapacity() {
        StorageUsage usage = usage();
        if (assess(usage) == CapacityStatus.CRITICAL) {
            meterRegistry.counter("kirinuki.storage.ingest.rejections").increment();
            throw new InsufficientStorageException(usage.usableBytes(), criticalBytes);
        }
    }

    public Health health() {
        try {
            Files.createDirectories(root);
            Path probe = Files.createTempFile(root, "health", ".probe");
            Files.deleteIfExists(probe);
            StorageUsage usage = usage();
            CapacityStatus status = assess(usage);
            Health.Builder builder = status == CapacityStatus.CRITICAL ? Health.down() : Health.up();
            return builder.withDetail("root", root)
                    .withDetail("capacity", status.name())
                    .withDetail("totalBytes", usage.totalBytes())
                    .withDetail("usableBytes", usage.usableBytes())
                    .withDetail("usedBytes", usage.usedBytes())
                    .withDetail("warningFreeBytes", warningBytes)
                    .withDetail("criticalFreeBytes", criticalBytes)
                    .build();
        } catch (IOException | RuntimeException exception) {
            return Health.down().withDetail("root", root).withException(exception).build();
        }
    }

    private double sample(Sample sample) {
        try {
            StorageUsage usage = usage();
            return switch (sample) {
                case TOTAL -> usage.totalBytes();
                case USABLE -> usage.usableBytes();
                case USED -> usage.usedBytes();
            };
        } catch (RuntimeException exception) {
            log.warn("Could not sample storage capacity", exception);
            return Double.NaN;
        }
    }

    public record StorageUsage(long totalBytes, long usableBytes) {
        public long usedBytes() {
            return Math.max(0, totalBytes - usableBytes);
        }
    }

    public enum CapacityStatus {
        HEALTHY,
        WARNING,
        CRITICAL
    }

    private enum Sample {
        TOTAL,
        USABLE,
        USED
    }
}
