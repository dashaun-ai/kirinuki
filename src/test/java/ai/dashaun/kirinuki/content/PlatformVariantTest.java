package ai.dashaun.kirinuki.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class PlatformVariantTest {

    private final ObjectMapper objectMapper = new JsonMapper();

    @Test
    void should_round_trip_x_variant() throws Exception {
        XVariant original = new XVariant("X", "tweet text", "thread text", List.of("java", "spring"));

        PlatformVariant deserialized = objectMapper.readValue(objectMapper.writeValueAsString(original),
                PlatformVariant.class);

        assertThat(deserialized).isInstanceOf(XVariant.class).satisfies(v -> assertThat(v).isEqualTo(original));
    }

    @Test
    void should_round_trip_youtube_variant() throws Exception {
        YouTubeVariant original = new YouTubeVariant("YouTube", "title text", "description text",
                List.of("spring boot", "java"));

        PlatformVariant deserialized = objectMapper.readValue(objectMapper.writeValueAsString(original),
                PlatformVariant.class);

        assertThat(deserialized).isInstanceOf(YouTubeVariant.class).satisfies(v -> assertThat(v).isEqualTo(original));
    }

    @Test
    void should_round_trip_linkedin_variant() throws Exception {
        LinkedInVariant original = new LinkedInVariant("LinkedIn", "post text", "carousel hook",
                List.of("java", "spring"), "follow for more");

        PlatformVariant deserialized = objectMapper.readValue(objectMapper.writeValueAsString(original),
                PlatformVariant.class);

        assertThat(deserialized).isInstanceOf(LinkedInVariant.class).satisfies(v -> assertThat(v).isEqualTo(original));
    }

    @Test
    void should_round_trip_tiktok_variant() throws Exception {
        TikTokVariant original = new TikTokVariant("TikTok", "caption text", "hook text", List.of("java", "spring"));

        PlatformVariant deserialized = objectMapper.readValue(objectMapper.writeValueAsString(original),
                PlatformVariant.class);

        assertThat(deserialized).isInstanceOf(TikTokVariant.class).satisfies(v -> assertThat(v).isEqualTo(original));
    }

    @Test
    void should_deserialize_shorts_as_tiktok_shape() throws Exception {
        String json = """
                {"shape":"tiktok","platform":"Shorts","caption":"c","hookText":"h","hashtags":["j"]}""";

        PlatformVariant deserialized = objectMapper.readValue(json, PlatformVariant.class);

        assertThat(deserialized).isInstanceOf(TikTokVariant.class)
                .extracting(PlatformVariant::platform)
                .isEqualTo("Shorts");
    }

    @Test
    void should_deserialize_legacy_platform_variants_without_losing_content() throws Exception {
        String json = """
                {
                  "clipIndex": 1,
                  "summary": "summary",
                  "keywords": [],
                  "tags": [],
                  "platforms": [
                    {
                      "platform": "LinkedIn",
                      "title": "Legacy LinkedIn title",
                      "caption": "Legacy LinkedIn caption",
                      "hashtags": ["java"],
                      "callToAction": "Comment below"
                    },
                    {
                      "platform": "Shorts",
                      "title": "Legacy Shorts title",
                      "caption": "Legacy Shorts caption",
                      "hashtags": ["spring"],
                      "callToAction": "Follow for more"
                    }
                  ]
                }
                """;

        ClipContent deserialized = objectMapper.readValue(json, ClipContent.class);

        assertThat(deserialized.platforms()).containsExactly(
                new LinkedInVariant("LinkedIn", "Legacy LinkedIn caption", "Legacy LinkedIn title",
                        List.of("java"), "Comment below"),
                new TikTokVariant("Shorts", "Legacy Shorts caption", "Legacy Shorts title", List.of("spring")));
    }

    @Test
    void should_deserialize_legacy_x_and_youtube_variants() throws Exception {
        String json = """
                [
                  {"platform":"X","title":"Thread idea","caption":"Legacy tweet","hashtags":["java"]},
                  {"platform":"YouTube","title":"Video title","caption":"Video description","hashtags":["spring"]}
                ]
                """;

        List<PlatformVariant> deserialized = objectMapper.readValue(json,
                objectMapper.getTypeFactory().constructCollectionType(List.class, PlatformVariant.class));

        assertThat(deserialized).containsExactly(
                new XVariant("X", "Legacy tweet", "Thread idea", List.of("java")),
                new YouTubeVariant("YouTube", "Video title", "Video description", List.of("spring")));
    }
}
