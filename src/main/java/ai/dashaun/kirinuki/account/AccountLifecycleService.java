package ai.dashaun.kirinuki.account;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountLifecycleService {
    private final AppUserRepository userRepository;
    private final AccountTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccountMailer mailer;
    private final SecureTokens tokens;
    private final AccountProperties properties;
    private final Clock clock;

    public AccountLifecycleService(AppUserRepository userRepository, AccountTokenRepository tokenRepository,
            PasswordEncoder passwordEncoder, AccountMailer mailer, SecureTokens tokens,
            AccountProperties properties, Clock clock) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailer = mailer;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void sendVerification(UUID userId) {
        AppUser user = userRepository.findById(userId).orElseThrow();
        if (user.isEmailVerified()) return;
        String raw = issue(user, AccountToken.Purpose.EMAIL_VERIFICATION, properties.verificationTokenTtl());
        mailer.sendVerification(user.getEmail(), user.getDisplayName(), url("/verify-email?token=", raw));
    }

    @Transactional
    public void verifyEmail(String rawToken) {
        AccountToken token = validToken(rawToken, AccountToken.Purpose.EMAIL_VERIFICATION);
        consume(token);
        AppUser user = userRepository.findById(token.getUserId()).orElseThrow();
        user.setEmailVerified(true);
    }

    @Transactional
    public void requestPasswordReset(String email) {
        userRepository.findByNormalizedEmail(normalize(email)).ifPresent(user -> {
            String raw = issue(user, AccountToken.Purpose.PASSWORD_RESET, properties.resetTokenTtl());
            mailer.sendPasswordReset(user.getEmail(), user.getDisplayName(), url("/reset-password?token=", raw));
        });
    }

    @Transactional
    public void resetPassword(PasswordResetForm form) {
        validatePassword(form.getPassword(), form.getConfirmPassword());
        AccountToken token = validToken(form.getToken(), AccountToken.Purpose.PASSWORD_RESET);
        consume(token);
        AppUser user = userRepository.findById(token.getUserId()).orElseThrow();
        user.setPasswordHash(passwordEncoder.encode(form.getPassword()));
        user.setSecurityStamp(UUID.randomUUID());
        tokenRepository.findByUserIdAndPurposeAndUsedAtIsNull(user.getId(), AccountToken.Purpose.PASSWORD_RESET)
                .forEach(other -> other.setUsedAt(clock.instant()));
    }

    @Transactional(readOnly = true)
    public boolean isValidPasswordResetToken(String rawToken) {
        return rawToken != null && tokenRepository.findByTokenHashAndPurpose(tokens.hash(rawToken),
                AccountToken.Purpose.PASSWORD_RESET)
                .filter(token -> token.getUsedAt() == null && token.getExpiresAt().isAfter(clock.instant())).isPresent();
    }

    private String issue(AppUser user, AccountToken.Purpose purpose, java.time.Duration ttl) {
        Instant now = clock.instant();
        tokenRepository.findByUserIdAndPurposeAndUsedAtIsNull(user.getId(), purpose)
                .forEach(existing -> existing.setUsedAt(now));
        String raw = tokens.create();
        tokenRepository.save(new AccountToken(UUID.randomUUID(), user.getId(), purpose, tokens.hash(raw),
                now.plus(ttl), null, now));
        return raw;
    }

    private AccountToken validToken(String raw, AccountToken.Purpose purpose) {
        if (raw == null || raw.isBlank()) throw new AccountActionException("This link is invalid or has expired.");
        AccountToken token = tokenRepository.findByTokenHashAndPurpose(tokens.hash(raw), purpose)
                .orElseThrow(() -> new AccountActionException("This link is invalid or has expired."));
        if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(clock.instant())) {
            throw new AccountActionException("This link is invalid or has expired.");
        }
        return token;
    }

    private void consume(AccountToken token) {
        if (tokenRepository.consume(token.getId(), clock.instant()) != 1) {
            throw new AccountActionException("This link has already been used.");
        }
    }

    private void validatePassword(String password, String confirmation) {
        if (password == null || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new AccountActionException("Password must be at least 12 characters and at most 72 UTF-8 bytes.");
        }
        if (!Objects.equals(password, confirmation)) throw new AccountActionException("Passwords do not match.");
    }

    private String url(String path, String token) { return properties.baseUrl() + path + token; }
    private String normalize(String email) { return email == null ? "" : email.strip().toLowerCase(java.util.Locale.ROOT); }
}
