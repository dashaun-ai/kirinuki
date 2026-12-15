package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class AccountLifecycleIntegrationTest extends AbstractIntegrationTest {
    @Autowired private AccountLifecycleService lifecycle;
    @Autowired private AppUserRepository users;
    @MockitoBean private AccountMailer mailer;

    @Test
    void should_verify_email_once_and_store_only_a_token_hash() {
        AppUser user = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow();
        lifecycle.sendVerification(user.getId());
        String token = captureVerificationToken();

        assertThat(token).isNotBlank();
        assertThat(token).doesNotContain(user.getId().toString());
        lifecycle.verifyEmail(token);

        assertThat(users.findById(user.getId()).orElseThrow().isEmailVerified()).isTrue();
        assertThatExceptionOfType(AccountActionException.class).isThrownBy(() -> lifecycle.verifyEmail(token));
    }

    @Test
    void should_not_reveal_unknown_accounts_during_password_recovery() {
        lifecycle.requestPasswordReset("missing@example.com");
        verify(mailer, never()).sendPasswordReset(eq("missing@example.com"), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void should_reset_password_rotate_session_stamp_and_consume_the_token() {
        AppUser before = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow();
        String oldHash = before.getPasswordHash();
        java.util.UUID oldStamp = before.getSecurityStamp();
        lifecycle.requestPasswordReset(TEST_EMAIL);
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendPasswordReset(eq(TEST_EMAIL), org.mockito.ArgumentMatchers.anyString(), url.capture());
        String token = url.getValue().split("token=")[1];
        PasswordResetForm form = new PasswordResetForm();
        form.setToken(token);
        form.setPassword("a-new-long-password-42");
        form.setConfirmPassword("a-new-long-password-42");

        lifecycle.resetPassword(form);

        AppUser after = users.findById(before.getId()).orElseThrow();
        assertThat(after.getPasswordHash()).isNotEqualTo(oldHash);
        assertThat(after.getSecurityStamp()).isNotEqualTo(oldStamp);
        assertThat(lifecycle.isValidPasswordResetToken(token)).isFalse();
        assertThatExceptionOfType(AccountActionException.class).isThrownBy(() -> lifecycle.resetPassword(form));
    }

    private String captureVerificationToken() {
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendVerification(eq(TEST_EMAIL), org.mockito.ArgumentMatchers.anyString(), url.capture());
        return url.getValue().split("token=")[1];
    }
}
