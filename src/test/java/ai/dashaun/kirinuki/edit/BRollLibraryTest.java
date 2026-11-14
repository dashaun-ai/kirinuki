package ai.dashaun.kirinuki.edit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;

class BRollLibraryTest {

    @TempDir
    Path directory;

    @Test
    void should_find_best_match_by_keyword() throws IOException {
        Files.writeString(directory.resolve("spring.png"), "");
        Files.writeString(directory.resolve("spring-ai-long-name.jpg"), "");
        Files.writeString(directory.resolve("spring-ai.png"), "");
        Files.writeString(directory.resolve("notes.txt"), "");

        BRollLibrary library = library(directory);

        assertThat(library.find("Spring AI tutorial")).contains(directory.resolve("spring-ai.png"));
    }

    @Test
    void should_return_empty_when_no_asset_matches() throws IOException {
        Files.writeString(directory.resolve("city-skyline.png"), "");

        assertThat(library(directory).find("spring ai")).isEmpty();
    }

    @Test
    void should_handle_missing_directory() {
        assertThat(library(directory.resolve("missing")).find("city")).isEmpty();
    }

    private BRollLibrary library(Path path) {
        KirinukiPipelineProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                "kirinuki.pipeline.edit.broll.directory", path.toString())))
                        .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
        return new BRollLibrary(properties);
    }
}
