package ai.dashaun.kirinuki.editor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class ProjectDocumentCompatibilityTest {

    @Test
    void should_apply_style_defaults_when_reading_an_older_project() {
        ProjectDocument document = new JsonMapper().readValue("""
                {
                  "sourceStart": 10.0,
                  "sourceDuration": 10.0,
                  "duration": 10.0,
                  "theme": "spring",
                  "shots": [{
                    "id": "shot", "in": 0.0, "out": 10.0, "sourceIn": 0.0, "block": "SOURCE",
                    "type": "SPEAKER", "zoom": 1.0
                  }],
                  "captions": [],
                  "captionStyle": {
                    "enabled": true, "template": "pop", "uppercase": false,
                    "fontSize": 78, "marginBottom": 200, "wordsPerCaption": 3, "position": "bottom"
                  },
                  "audio": {"sourceVolume": 1.0, "musicVolume": 0.0}
                }
                """, ProjectDocument.class);

        assertThat(document.framing().mode()).isEqualTo("auto");
        assertThat(document.captionStyle().appearance().fontWeight()).isEqualTo(700);
        assertThat(document.captionStyle().appearance().textColor()).isEqualTo("#FFFFFF");
        assertThat(document.shots().getFirst().framing()).isNull();
    }
}
