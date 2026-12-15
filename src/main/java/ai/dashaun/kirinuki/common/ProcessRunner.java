package ai.dashaun.kirinuki.common;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ProcessRunner {

    private static final Logger log = LoggerFactory.getLogger(ProcessRunner.class);
    private static final long CANCELLATION_POLL_MILLIS = 100;

    private final ObservationRegistry observationRegistry;

    public ProcessRunner(ObservationRegistry observationRegistry) {
        this.observationRegistry = observationRegistry;
    }

    public String run(String tool, List<String> command, Duration timeout) {
        return run(tool, command, timeout, line -> {
        }, () -> false);
    }

    public String run(String tool, List<String> command, Duration timeout, Consumer<String> outputLines,
            BooleanSupplier cancellationRequested) {
        Observation observation = Observation.createNotStarted("kirinuki.tool", observationRegistry)
                .lowCardinalityKeyValue("tool", tool)
                .start();
        try (Observation.Scope scope = observation.openScope()) {
            String output = execute(tool, command, timeout, outputLines, cancellationRequested);
            observation.lowCardinalityKeyValue("outcome", "completed");
            return output;
        } catch (ProcessCancelledException exception) {
            observation.error(exception).lowCardinalityKeyValue("outcome", "cancelled");
            throw exception;
        } catch (RuntimeException exception) {
            observation.error(exception).lowCardinalityKeyValue("outcome", "failed");
            throw exception;
        } finally {
            observation.stop();
        }
    }

    private String execute(String tool, List<String> command, Duration timeout, Consumer<String> outputLines,
            BooleanSupplier cancellationRequested) {
        log.debug("Running {}: {}", tool, String.join(" ", command));
        ExecutorService drains = Executors.newVirtualThreadPerTaskExecutor();
        Process process = null;
        try {
            if (cancellationRequested.getAsBoolean()) {
                throw new ProcessCancelledException(tool);
            }
            Process started = start(tool, command);
            process = started;
            Future<String> standardOutput = drains.submit(() -> readFully(started.getInputStream(), outputLines));
            Future<String> errorOutput = drains.submit(() -> readFully(started.getErrorStream(), line -> {
            }));

            await(started, tool, timeout, cancellationRequested);
            if (started.exitValue() != 0) {
                throw new ExternalToolException(tool,
                        "exited with %d: %s".formatted(started.exitValue(), errorOutput.get().strip()));
            }
            return standardOutput.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ExternalToolException(tool, "was interrupted", exception);
        } catch (ExecutionException exception) {
            throw new ExternalToolException(tool, "output could not be read", exception.getCause());
        } finally {
            if (process != null) {
                kill(process);
            }
            drains.close();
        }
    }

    private void await(Process process, String tool, Duration timeout, BooleanSupplier cancellationRequested)
            throws InterruptedException {
        long startedAt = System.nanoTime();
        long timeoutNanos = timeout.toNanos();
        while (!process.waitFor(CANCELLATION_POLL_MILLIS, TimeUnit.MILLISECONDS)) {
            if (cancellationRequested.getAsBoolean()) {
                throw new ProcessCancelledException(tool);
            }
            if (System.nanoTime() - startedAt >= timeoutNanos) {
                throw new ExternalToolException(tool, "timed out after " + timeout);
            }
        }
        if (cancellationRequested.getAsBoolean()) {
            throw new ProcessCancelledException(tool);
        }
    }

    private void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private Process start(String tool, List<String> command) {
        try {
            Process process = new ProcessBuilder(command).start();
            process.getOutputStream().close();
            return process;
        } catch (IOException exception) {
            throw new ToolNotAvailableException(tool, exception);
        }
    }

    private String readFully(InputStream stream, Consumer<String> outputLines) throws IOException {
        try (stream) {
            StringBuilder output = new StringBuilder();
            StringBuilder line = new StringBuilder();
            char[] buffer = new char[8192];
            try (var reader = new java.io.InputStreamReader(stream, StandardCharsets.UTF_8)) {
                int count;
                while ((count = reader.read(buffer)) >= 0) {
                    output.append(buffer, 0, count);
                    for (int index = 0; index < count; index++) {
                        char character = buffer[index];
                        if (character == '\n') {
                            int length = line.length();
                            if (length > 0 && line.charAt(length - 1) == '\r') {
                                line.setLength(length - 1);
                            }
                            outputLines.accept(line.toString());
                            line.setLength(0);
                        } else {
                            line.append(character);
                        }
                    }
                }
            }
            if (!line.isEmpty()) {
                outputLines.accept(line.toString());
            }
            return output.toString();
        }
    }
}
