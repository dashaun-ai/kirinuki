package ai.dashaun.kirinuki.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.file.Path;
import java.time.Duration;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.health.contributor.Status;
import org.springframework.util.unit.DataSize;

import ai.dashaun.kirinuki.common.InsufficientStorageException;
import ai.dashaun.kirinuki.config.KirinukiStorageProperties;
import ai.dashaun.kirinuki.storage.StorageMonitor.CapacityStatus;
import ai.dashaun.kirinuki.storage.StorageMonitor.StorageUsage;

class StorageMonitorTest {

    @TempDir
    Path root;

    @Test
    void should_classify_free_space_against_both_thresholds() {
        StorageMonitor monitor = monitor(new SimpleMeterRegistry());

        assertThat(monitor.assess(new StorageUsage(10_000, 3_000))).isEqualTo(CapacityStatus.HEALTHY);
        assertThat(monitor.assess(new StorageUsage(10_000, 2_000))).isEqualTo(CapacityStatus.WARNING);
        assertThat(monitor.assess(new StorageUsage(10_000, 1_000))).isEqualTo(CapacityStatus.CRITICAL);
    }

    @Test
    void should_reject_ingest_and_count_the_rejection_when_free_space_is_critical() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        StorageMonitor monitor = new StorageMonitor(properties(), meters) {
            @Override
            public StorageUsage usage() {
                return new StorageUsage(10_000, 999);
            }
        };

        assertThatExceptionOfType(InsufficientStorageException.class)
                .isThrownBy(monitor::requireIngestCapacity)
                .withMessageContaining("Delete unused videos");
        assertThat(meters.get("kirinuki.storage.ingest.rejections").counter().count()).isEqualTo(1);
    }

    @Test
    void should_expose_capacity_through_health_and_metrics() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        StorageMonitor monitor = monitor(meters);

        assertThat(monitor.health().getStatus()).isEqualTo(Status.UP);
        assertThat(monitor.health().getDetails()).containsKeys("capacity", "totalBytes", "usableBytes", "usedBytes");
        assertThat(meters.get("kirinuki.storage.bytes").tag("kind", "total").gauge().value()).isPositive();
        assertThat(meters.get("kirinuki.storage.bytes").tag("kind", "usable").gauge().value()).isPositive();
        assertThat(meters.get("kirinuki.storage.bytes").tag("kind", "used").gauge().value()).isNotNegative();
    }

    @Test
    void should_reject_inconsistent_thresholds() {
        KirinukiStorageProperties invalid = new KirinukiStorageProperties(root, DataSize.ofBytes(500),
                DataSize.ofBytes(1_000), Duration.ofHours(1), Duration.ofMinutes(1), Duration.ofHours(24),
                Duration.ofDays(7), true);

        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> new StorageMonitor(invalid, new SimpleMeterRegistry()));
    }

    private StorageMonitor monitor(SimpleMeterRegistry meters) {
        return new StorageMonitor(properties(), meters);
    }

    private KirinukiStorageProperties properties() {
        return new KirinukiStorageProperties(root, DataSize.ofBytes(2_000), DataSize.ofBytes(1_000),
                Duration.ofHours(1), Duration.ofMinutes(1), Duration.ofHours(24), Duration.ofDays(7), true);
    }
}
