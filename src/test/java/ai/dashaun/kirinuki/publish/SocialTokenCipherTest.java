package ai.dashaun.kirinuki.publish;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.config.KirinukiSocialProperties;

class SocialTokenCipherTest {

    @Test
    void encrypts_credentials_with_a_unique_nonce() {
        SocialTokenCipher cipher = new SocialTokenCipher(properties(
                "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="));

        String first = cipher.encrypt("access-token");
        String second = cipher.encrypt("access-token");

        assertThat(first).isNotEqualTo(second).doesNotContain("access-token");
        assertThat(cipher.decrypt(first)).isEqualTo("access-token");
        assertThat(cipher.decrypt(second)).isEqualTo("access-token");
    }

    @Test
    void rejects_missing_or_incorrect_encryption_keys() {
        assertThatThrownBy(() -> new SocialTokenCipher(properties("")).requireConfigured())
                .isInstanceOf(SocialPublishingException.class).hasMessageContaining("SOCIAL_TOKEN_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new SocialTokenCipher(properties("c2hvcnQ=")).requireConfigured())
                .isInstanceOf(SocialPublishingException.class);
    }

    private KirinukiSocialProperties properties(String key) {
        return new Binder(new MapConfigurationPropertySource(Map.of("kirinuki.social.token-encryption-key", key)))
                .bindOrCreate("kirinuki.social", KirinukiSocialProperties.class);
    }
}
