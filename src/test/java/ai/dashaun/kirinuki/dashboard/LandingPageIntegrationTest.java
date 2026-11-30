package ai.dashaun.kirinuki.dashboard;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class LandingPageIntegrationTest extends AbstractIntegrationTest {

    @Test
    void should_render_the_landing_page_at_the_root() {
        String body = client.get().uri("/")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("Long stories.", "Short <em>masterpieces.</em>", "href=\"/studio\"", "/css/landing.css");
    }

    @Test
    void should_render_the_existing_library_at_the_studio_route() {
        String body = client.get().uri("/studio")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertThat(body).contains("Kirinuki — Library", "No videos yet");
    }
}
