package ai.dashaun.kirinuki.publish;

import static ai.dashaun.kirinuki.account.Workspace.LEGACY_WORKSPACE_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.sun.net.httpserver.HttpServer;

import ai.dashaun.kirinuki.account.CurrentWorkspace;
import ai.dashaun.kirinuki.account.SecureTokens;
import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import tools.jackson.databind.json.JsonMapper;

class SocialConnectionServiceTest {

    @Test
    void completes_oauth_with_session_state_and_stores_only_encrypted_tokens() throws Exception {
        Fixture fixture = new Fixture();
        MockHttpSession session = new MockHttpSession();
        String authorization = fixture.service.authorizationUrl(SocialPlatform.YOUTUBE, session);
        String state = UriComponentsBuilder.fromUriString(authorization).build().getQueryParams().getFirst("state");

        SocialConnection connection = fixture.service.complete(SocialPlatform.YOUTUBE, "authorization-code", state, session);

        assertThat(connection.getExternalAccountId()).isEqualTo("channel-id");
        assertThat(connection.getExternalAccountName()).isEqualTo("Test channel");
        assertThat(connection.getAccessToken()).doesNotContain("access-token");
        assertThat(fixture.cipher.decrypt(connection.getAccessToken())).isEqualTo("access-token");
        assertThat(fixture.cipher.decrypt(connection.getRefreshToken())).isEqualTo("refresh-token");
        assertThat(fixture.tokenRequest.get()).contains("code=authorization-code", "grant_type=authorization_code");
    }

    @Test
    void rejects_an_invalid_oauth_state_before_exchanging_the_code() throws Exception {
        Fixture fixture = new Fixture();
        MockHttpSession session = new MockHttpSession();
        fixture.service.authorizationUrl(SocialPlatform.YOUTUBE, session);

        assertThatThrownBy(() -> fixture.service.complete(SocialPlatform.YOUTUBE, "code", "wrong-state", session))
                .isInstanceOf(SocialPublishingException.class).hasMessageContaining("state");
        verify(fixture.repository, never()).save(any());
    }

    @Test
    void refreshes_expired_access_without_losing_an_existing_refresh_token() throws Exception {
        Fixture fixture = new Fixture();
        Instant now = fixture.clock.instant();
        SocialConnection existing = new SocialConnection(java.util.UUID.randomUUID(), LEGACY_WORKSPACE_ID,
                SocialPlatform.YOUTUBE, "channel-id", "Test channel", fixture.cipher.encrypt("expired"),
                fixture.cipher.encrypt("original-refresh"), now.minusSeconds(60), "scope", false, now, now);
        when(fixture.repository.findLockedById(existing.getId())).thenReturn(Optional.of(existing));

        String access = fixture.service.accessToken(existing.getId());

        assertThat(access).isEqualTo("new-access");
        assertThat(fixture.cipher.decrypt(existing.getAccessToken())).isEqualTo("new-access");
        assertThat(fixture.cipher.decrypt(existing.getRefreshToken())).isEqualTo("original-refresh");
        assertThat(fixture.tokenRequest.get()).contains("grant_type=refresh_token", "refresh_token=original-refresh");
    }

    private static class Fixture {
        final SocialConnectionRepository repository = mock(SocialConnectionRepository.class);
        final CurrentWorkspace currentWorkspace = mock(CurrentWorkspace.class);
        final SocialTokenCipher cipher;
        final SocialConnectionService service;
        final Clock clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);
        final java.util.concurrent.atomic.AtomicReference<String> tokenRequest = new java.util.concurrent.atomic.AtomicReference<>();
        final HttpServer server;

        Fixture() throws Exception {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            String baseUrl = "http://localhost:" + server.getAddress().getPort();
            server.createContext("/token", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                tokenRequest.set(body);
                String response = body.contains("grant_type=refresh_token")
                        ? "{\"access_token\":\"new-access\",\"expires_in\":3600}"
                        : "{\"access_token\":\"access-token\",\"refresh_token\":\"refresh-token\",\"expires_in\":3600}";
                byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.createContext("/youtube/v3/channels", exchange -> {
                byte[] bytes = "{\"items\":[{\"id\":\"channel-id\",\"snippet\":{\"title\":\"Test channel\"}}]}"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            KirinukiSocialProperties properties = new Binder(new MapConfigurationPropertySource(Map.of(
                    "kirinuki.social.token-encryption-key", "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
                    "kirinuki.social.base-url", baseUrl,
                    "kirinuki.social.youtube.client-id", "client",
                    "kirinuki.social.youtube.client-secret", "secret",
                    "kirinuki.social.youtube.token-endpoint", baseUrl + "/token",
                    "kirinuki.social.youtube.api-endpoint", baseUrl)))
                    .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
            cipher = new SocialTokenCipher(properties);
            when(currentWorkspace.id()).thenReturn(LEGACY_WORKSPACE_ID);
            when(repository.findByWorkspaceIdAndPlatform(LEGACY_WORKSPACE_ID, SocialPlatform.YOUTUBE))
                    .thenReturn(Optional.empty());
            when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            service = new SocialConnectionService(repository, properties, currentWorkspace, cipher, new SecureTokens(),
                    RestClient.builder(), new JsonMapper(), clock);
        }
    }
}
