package ai.dashaun.kirinuki.publish;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import ai.dashaun.kirinuki.account.CurrentWorkspace;
import ai.dashaun.kirinuki.account.SecureTokens;
import ai.dashaun.kirinuki.config.KirinukiSocialProperties;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class SocialConnectionService {

    private static final String SESSION_PREFIX = "social.oauth.";
    private static final long AUTHORIZATION_TTL_SECONDS = 600;

    private final SocialConnectionRepository repository;
    private final KirinukiSocialProperties properties;
    private final CurrentWorkspace currentWorkspace;
    private final SocialTokenCipher cipher;
    private final SecureTokens tokens;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public SocialConnectionService(SocialConnectionRepository repository, KirinukiSocialProperties properties,
            CurrentWorkspace currentWorkspace, SocialTokenCipher cipher, SecureTokens tokens,
            RestClient.Builder restClientBuilder, ObjectMapper objectMapper, Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.currentWorkspace = currentWorkspace;
        this.cipher = cipher;
        this.tokens = tokens;
        this.restClient = restClientBuilder.build();
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public java.util.List<SocialConnectionView> connections() {
        Map<SocialPlatform, SocialConnection> connected = new LinkedHashMap<>();
        repository.findByWorkspaceIdOrderByPlatform(currentWorkspace.id())
                .forEach(connection -> connected.put(connection.getPlatform(), connection));
        return Arrays.stream(SocialPlatform.values()).map(platform -> {
            SocialConnection connection = connected.get(platform);
            return new SocialConnectionView(platform, platform.displayName(),
                    properties.provider(platform).configured(), connection != null,
                    connection == null ? null : connection.getExternalAccountName(),
                    connection != null && connection.isAutoPublish());
        }).toList();
    }

    public String authorizationUrl(SocialPlatform platform, HttpSession session) {
        KirinukiSocialProperties.Provider provider = properties.provider(platform);
        if (!provider.configured()) {
            throw new SocialPublishingException(platform.displayName() + " OAuth is not configured. Set "
                    + environmentPrefix(platform) + "_CLIENT_ID and " + environmentPrefix(platform) + "_CLIENT_SECRET.");
        }
        cipher.requireConfigured();
        String state = tokens.create();
        String verifier = tokens.create() + tokens.create();
        session.setAttribute(sessionKey(platform), new OAuthAuthorization(state, verifier, currentWorkspace.id(),
                clock.instant()));
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(properties.authorizationEndpoint(platform))
                .queryParam("response_type", "code")
                .queryParam("redirect_uri", callbackUrl(platform))
                .queryParam("state", state)
                .queryParam("scope", String.join(platform == SocialPlatform.TIKTOK ? "," : " ", platform.scopes()));
        if (platform == SocialPlatform.TIKTOK) {
            uri.queryParam("client_key", provider.clientId());
        } else {
            uri.queryParam("client_id", provider.clientId());
        }
        if (platform == SocialPlatform.YOUTUBE) {
            uri.queryParam("access_type", "offline").queryParam("prompt", "consent");
        }
        if (platform == SocialPlatform.X) {
            uri.queryParam("code_challenge", pkceChallenge(verifier)).queryParam("code_challenge_method", "S256");
        }
        return uri.build().encode().toUriString();
    }

    @Transactional
    public SocialConnection complete(SocialPlatform platform, String code, String state, HttpSession session) {
        OAuthAuthorization authorization = authorization(platform, session);
        if (state == null || !MessageDigest.isEqual(authorization.state().getBytes(StandardCharsets.UTF_8),
                state.getBytes(StandardCharsets.UTF_8))) {
            throw new SocialPublishingException("The social authorization state is invalid. Start the connection again.");
        }
        if (!authorization.workspaceId().equals(currentWorkspace.id())
                || authorization.createdAt().plusSeconds(AUTHORIZATION_TTL_SECONDS).isBefore(clock.instant())) {
            throw new SocialPublishingException("The social authorization expired or belongs to another workspace.");
        }
        session.removeAttribute(sessionKey(platform));
        JsonNode token = exchangeCode(platform, code, authorization.verifier());
        String accessToken = requiredText(token, "access_token", platform);
        Profile profile = profile(platform, accessToken, token);
        Instant now = clock.instant();
        SocialConnection connection = repository.findByWorkspaceIdAndPlatform(currentWorkspace.id(), platform)
                .orElseGet(() -> new SocialConnection(UUID.randomUUID(), currentWorkspace.id(), platform,
                        profile.id(), profile.name(), "", null, null, "", false, now, now));
        connection.setExternalAccountId(profile.id());
        connection.setExternalAccountName(profile.name());
        applyToken(connection, token, accessToken);
        connection.setUpdatedAt(now);
        return repository.save(connection);
    }

    @Transactional
    public String accessToken(UUID connectionId) {
        SocialConnection connection = repository.findLockedById(connectionId)
                .orElseThrow(() -> new SocialPublishingException("The social account is no longer connected."));
        if (connection.getTokenExpiresAt() == null
                || connection.getTokenExpiresAt().isAfter(clock.instant().plusSeconds(60))) {
            return cipher.decrypt(connection.getAccessToken());
        }
        if (connection.getRefreshToken() == null && connection.getPlatform() != SocialPlatform.INSTAGRAM) {
            throw new SocialPublishingException(connection.getPlatform().displayName()
                    + " access expired and no refresh token is available. Reconnect the account.");
        }
        JsonNode token = refresh(connection);
        String accessToken = requiredText(token, "access_token", connection.getPlatform());
        applyToken(connection, token, accessToken);
        connection.setUpdatedAt(clock.instant());
        repository.save(connection);
        return accessToken;
    }

    @Transactional
    public void disconnect(SocialPlatform platform) {
        repository.findByWorkspaceIdAndPlatform(currentWorkspace.id(), platform).ifPresent(repository::delete);
    }

    @Transactional
    public void autoPublish(SocialPlatform platform, boolean enabled) {
        SocialConnection connection = repository.findByWorkspaceIdAndPlatform(currentWorkspace.id(), platform)
                .orElseThrow(() -> new SocialPublishingException("Connect " + platform.displayName() + " first."));
        connection.setAutoPublish(enabled);
        connection.setUpdatedAt(clock.instant());
        repository.save(connection);
    }

    public String callbackUrl(SocialPlatform platform) {
        return properties.baseUrl().replaceAll("/$", "") + "/connections/social/" + platform.id() + "/callback";
    }

    private OAuthAuthorization authorization(SocialPlatform platform, HttpSession session) {
        Object value = session.getAttribute(sessionKey(platform));
        if (!(value instanceof OAuthAuthorization authorization)) {
            throw new SocialPublishingException("No social authorization is in progress. Start the connection again.");
        }
        return authorization;
    }

    private JsonNode exchangeCode(SocialPlatform platform, String code, String verifier) {
        if (code == null || code.isBlank()) {
            throw new SocialPublishingException(platform.displayName() + " did not return an authorization code.");
        }
        KirinukiSocialProperties.Provider provider = properties.provider(platform);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", callbackUrl(platform));
        if (platform != SocialPlatform.X) {
            form.add("client_id", provider.clientId());
            form.add("client_secret", provider.clientSecret());
        }
        if (platform == SocialPlatform.TIKTOK) {
            form.set("client_key", provider.clientId());
            form.remove("client_id");
        }
        if (platform == SocialPlatform.X) {
            form.add("code_verifier", verifier);
        }
        JsonNode token = tokenRequest(platform, form);
        if (platform != SocialPlatform.INSTAGRAM) {
            return token;
        }
        String longLived = restClient.get().uri(UriComponentsBuilder
                .fromUriString(properties.apiEndpoint(platform) + "/access_token")
                .queryParam("grant_type", "ig_exchange_token")
                .queryParam("client_secret", provider.clientSecret())
                .queryParam("access_token", requiredText(token, "access_token", platform))
                .build().encode().toUri()).retrieve().body(String.class);
        JsonNode longToken = objectMapper.readTree(longLived);
        if (token.has("user_id")) {
            ((tools.jackson.databind.node.ObjectNode) longToken).put("user_id", token.path("user_id").asLong());
        }
        return longToken;
    }

    private JsonNode refresh(SocialConnection connection) {
        SocialPlatform platform = connection.getPlatform();
        KirinukiSocialProperties.Provider provider = properties.provider(platform);
        if (platform == SocialPlatform.INSTAGRAM) {
            String response = restClient.get().uri(UriComponentsBuilder
                    .fromUriString(properties.apiEndpoint(platform) + "/refresh_access_token")
                    .queryParam("grant_type", "ig_refresh_token")
                    .queryParam("access_token", cipher.decrypt(connection.getAccessToken()))
                    .build().encode().toUri()).retrieve().body(String.class);
            return objectMapper.readTree(response);
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", cipher.decrypt(connection.getRefreshToken()));
        if (platform != SocialPlatform.X) {
            form.add("client_id", provider.clientId());
            form.add("client_secret", provider.clientSecret());
        }
        if (platform == SocialPlatform.TIKTOK) {
            form.set("client_key", provider.clientId());
            form.remove("client_id");
        }
        return tokenRequest(platform, form);
    }

    private JsonNode tokenRequest(SocialPlatform platform, MultiValueMap<String, String> form) {
        KirinukiSocialProperties.Provider provider = properties.provider(platform);
        RestClient.RequestBodySpec request = restClient.post().uri(properties.tokenEndpoint(platform))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).accept(MediaType.APPLICATION_JSON);
        if (platform == SocialPlatform.X) {
            String credentials = provider.clientId() + ":" + provider.clientSecret();
            request.header(HttpHeaders.AUTHORIZATION,
                    "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }
        String response = request.body(form).retrieve().body(String.class);
        return objectMapper.readTree(response);
    }

    private Profile profile(SocialPlatform platform, String accessToken, JsonNode token) {
        return switch (platform) {
            case YOUTUBE -> {
                JsonNode response = authorizedGet(platform,
                        properties.apiEndpoint(platform) + "/youtube/v3/channels?part=snippet&mine=true", accessToken);
                JsonNode channel = response.path("items").path(0);
                if (channel.path("id").asText().isBlank()) {
                    throw new SocialPublishingException("No YouTube channel was returned for this account.");
                }
                yield new Profile(channel.path("id").asText(), channel.path("snippet").path("title").asText("YouTube channel"));
            }
            case TIKTOK -> {
                JsonNode response = authorizedGet(platform, properties.apiEndpoint(platform)
                        + "/v2/user/info/basic/?fields=open_id,display_name", accessToken).path("data").path("user");
                String id = response.path("open_id").asText(token.path("open_id").asText());
                if (id.isBlank()) {
                    throw new SocialPublishingException("TikTok did not return an account identifier.");
                }
                yield new Profile(id, response.path("display_name").asText("TikTok account"));
            }
            case LINKEDIN -> {
                JsonNode response = authorizedGet(platform, properties.apiEndpoint(platform) + "/v2/userinfo", accessToken);
                yield new Profile(requiredText(response, "sub", platform), response.path("name").asText("LinkedIn member"));
            }
            case X -> {
                JsonNode response = authorizedGet(platform, properties.apiEndpoint(platform) + "/2/users/me", accessToken)
                        .path("data");
                yield new Profile(requiredText(response, "id", platform), response.path("username").asText("X account"));
            }
            case INSTAGRAM -> {
                String id = token.path("user_id").asText();
                if (id.isBlank()) {
                    throw new SocialPublishingException("Instagram did not return an account identifier.");
                }
                JsonNode response = authorizedGet(platform, properties.apiEndpoint(platform) + "/" + id
                        + "?fields=user_id,username", accessToken);
                yield new Profile(id, response.path("username").asText("Instagram professional account"));
            }
        };
    }

    private JsonNode authorizedGet(SocialPlatform platform, String uri, String accessToken) {
        String response = restClient.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve().body(String.class);
        return objectMapper.readTree(response);
    }

    private void applyToken(SocialConnection connection, JsonNode token, String accessToken) {
        connection.setAccessToken(cipher.encrypt(accessToken));
        if (token.hasNonNull("refresh_token") && !token.path("refresh_token").asText().isBlank()) {
            connection.setRefreshToken(cipher.encrypt(token.path("refresh_token").asText()));
        }
        long expiresIn = token.path("expires_in").asLong(0);
        connection.setTokenExpiresAt(expiresIn > 0 ? clock.instant().plusSeconds(expiresIn) : null);
        connection.setScopes(token.path("scope").asText(String.join(" ", connection.getPlatform().scopes())));
    }

    private String requiredText(JsonNode value, String field, SocialPlatform platform) {
        String text = value.path(field).asText();
        if (text.isBlank()) {
            throw new SocialPublishingException(platform.displayName() + " did not return " + field + ".");
        }
        return text;
    }

    private String environmentPrefix(SocialPlatform platform) {
        return "SOCIAL_" + platform.name();
    }

    private String sessionKey(SocialPlatform platform) {
        return SESSION_PREFIX + platform.id();
    }

    private String pkceChallenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record OAuthAuthorization(String state, String verifier, UUID workspaceId, Instant createdAt) {
    }

    private record Profile(String id, String name) {
    }
}
