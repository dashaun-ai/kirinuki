package ai.dashaun.kirinuki.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class ProcessRunnerTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final ProcessRunner processRunner = new ProcessRunner(io.micrometer.observation.ObservationRegistry.create());

    @Test
    void should_return_the_standard_output_when_the_tool_succeeds() {
        String output = processRunner.run("sh", List.of("sh", "-c", "printf 'candidate scored'"), TIMEOUT);

        assertThat(output).isEqualTo("candidate scored");
    }

    @Test
    void should_record_a_tool_observation_when_the_command_completes() {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry meters =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        io.micrometer.observation.ObservationRegistry registry =
                io.micrometer.observation.ObservationRegistry.create();
        registry.observationConfig().observationHandler(
                new io.micrometer.core.instrument.observation.DefaultMeterObservationHandler(meters));
        ProcessRunner observed = new ProcessRunner(registry);

        observed.run("sh", List.of("sh", "-c", "exit 0"), TIMEOUT);

        assertThat(meters.get("kirinuki.tool").tag("tool", "sh").tag("outcome", "completed").timer().count())
                .isEqualTo(1);
    }

    @Test
    void should_drain_output_larger_than_the_pipe_buffer_without_deadlocking() {
        String output = processRunner.run("sh", List.of("sh", "-c", "yes kirinuki | head -c 200000"), TIMEOUT);

        assertThat(output).hasSize(200000);
    }

    @Test
    void should_report_the_exit_code_and_error_output_when_the_tool_fails() {
        assertThatExceptionOfType(ExternalToolException.class)
                .isThrownBy(() -> processRunner.run("ffmpeg",
                        List.of("sh", "-c", "printf 'no such filter' >&2; exit 3"), TIMEOUT))
                .withMessageContaining("ffmpeg exited with 3: no such filter");
    }

    @Test
    void should_report_the_tool_as_unavailable_when_the_binary_is_not_on_the_path() {
        assertThatExceptionOfType(ToolNotAvailableException.class)
                .isThrownBy(() -> processRunner.run("whisper-ctranslate2",
                        List.of("kirinuki-binary-that-does-not-exist"), TIMEOUT))
                .withMessageContaining("is it on PATH?");
    }

    @Test
    void should_kill_the_tool_when_it_outruns_its_timeout() {
        assertThatExceptionOfType(ExternalToolException.class)
                .isThrownBy(() -> processRunner.run("yt-dlp", List.of("sh", "-c", "sleep 30"),
                        Duration.ofMillis(200)))
                .withMessageContaining("yt-dlp timed out after PT0.2S");
    }

    @Test
    void should_give_up_at_the_timeout_even_when_the_tool_spawned_children() {
        long startedAt = System.nanoTime();

        assertThatExceptionOfType(ExternalToolException.class)
                .isThrownBy(() -> processRunner.run("ffmpeg", List.of("sh", "-c", "sleep 30"),
                        Duration.ofMillis(200)));

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void should_stream_complete_output_lines_without_changing_the_returned_output() {
        List<String> lines = new ArrayList<>();

        String output = processRunner.run("sh", List.of("sh", "-c", "printf 'first\\nsecond'"), TIMEOUT,
                lines::add, () -> false);

        assertThat(lines).containsExactly("first", "second");
        assertThat(output).isEqualTo("first\nsecond");
    }

    @Test
    void should_kill_the_tool_when_cancellation_is_requested() {
        AtomicBoolean cancelled = new AtomicBoolean();
        long startedAt = System.nanoTime();

        assertThatExceptionOfType(ProcessCancelledException.class)
                .isThrownBy(() -> processRunner.run("yt-dlp",
                        List.of("sh", "-c", "printf 'ready\\n'; sleep 30"), TIMEOUT,
                        line -> {
                            if (line.equals("ready")) {
                                cancelled.set(true);
                            }
                        }, cancelled::get));

        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void should_not_start_the_tool_when_cancellation_was_already_requested() {
        assertThatExceptionOfType(ProcessCancelledException.class)
                .isThrownBy(() -> processRunner.run("yt-dlp", List.of("sh", "-c", "exit 99"), TIMEOUT,
                        line -> {
                        }, () -> true));
    }
}
