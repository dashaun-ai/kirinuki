package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class TotpServiceTest {
    private final Clock clock = Clock.fixed(Instant.ofEpochSecond(59), ZoneOffset.UTC);
    private final TotpService totp = new TotpService(clock);

    @Test
    void should_match_the_rfc_6238_sha1_vector() {
        assertThat(totp.verify("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "287082")).isTrue();
        assertThat(totp.verify("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "287083")).isFalse();
    }

    @Test
    void should_generate_a_round_trip_secret_and_safe_enrollment_uri() {
        String secret = totp.newSecret();
        assertThat(secret).matches("[A-Z2-7]{32}");
        assertThat(totp.enrollmentUri("creator+test@example.com", secret))
                .startsWith("otpauth://totp/Kirinuki%3Acreator%2Btest%40example.com")
                .contains("issuer=Kirinuki", "digits=6", "period=30");
    }

    @Test
    void should_reject_malformed_codes_and_secrets() {
        assertThat(totp.verify("not-base32!", "123456")).isFalse();
        assertThat(totp.verify("GEZDGNBVGY3TQOJQ", "abcdef")).isFalse();
    }
}
