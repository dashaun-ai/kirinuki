package ai.dashaun.kirinuki.account;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MfaService {
    private final AppUserRepository userRepository;
    private final MfaRecoveryCodeRepository recoveryRepository;
    private final TotpService totp;
    private final SecureTokens tokens;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public MfaService(AppUserRepository userRepository, MfaRecoveryCodeRepository recoveryRepository,
            TotpService totp, SecureTokens tokens, PasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.recoveryRepository = recoveryRepository;
        this.totp = totp;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public MfaEnrollment beginEnrollment(UUID userId, String password) {
        AppUser user = userRepository.findById(userId).orElseThrow();
        requirePassword(user, password);
        if (user.isMfaEnabled()) throw new AccountActionException("MFA is already enabled.");
        if (user.getMfaSecret() == null) user.setMfaSecret(totp.newSecret());
        return new MfaEnrollment(user.getMfaSecret(), totp.enrollmentUri(user.getEmail(), user.getMfaSecret()));
    }

    @Transactional
    public List<String> enable(UUID userId, String password, String code) {
        AppUser user = userRepository.findById(userId).orElseThrow();
        requirePassword(user, password);
        if (!totp.verify(user.getMfaSecret(), code)) throw new AccountActionException("Enter a valid 6-digit code.");
        user.setMfaEnabled(true);
        recoveryRepository.deleteByUserId(userId);
        List<String> recoveryCodes = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            String codeValue = randomCode();
            recoveryCodes.add(codeValue);
            recoveryRepository.save(new MfaRecoveryCode(UUID.randomUUID(), userId, tokens.hash(normalizeRecovery(codeValue)),
                    null, clock.instant()));
        }
        return recoveryCodes;
    }

    private void requirePassword(AppUser user, String password) {
        if (password == null || password.isBlank() || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new AccountActionException("Enter your current password.");
        }
    }

    @Transactional
    public void disable(UUID userId, String credential) {
        if (credential == null || credential.isBlank()) {
            throw new AccountActionException("Enter your password, a valid authenticator code, or a recovery code.");
        }
        AppUser user = userRepository.findById(userId).orElseThrow();
        boolean verified = passwordEncoder.matches(credential, user.getPasswordHash()) || totp.verify(user.getMfaSecret(), credential)
                || consumeRecoveryCode(userId, credential);
        if (!verified) {
            throw new AccountActionException("Enter your password, a valid authenticator code, or a recovery code.");
        }
        user.setMfaEnabled(false);
        user.setMfaSecret(null);
        recoveryRepository.deleteByUserId(userId);
    }

    @Transactional(readOnly = true)
    public boolean verify(UUID userId, String code) {
        AppUser user = userRepository.findById(userId).orElseThrow();
        return user.isMfaEnabled() && totp.verify(user.getMfaSecret(), code);
    }

    @Transactional
    public boolean useRecoveryCode(UUID userId, String code) {
        return code != null && !code.isBlank() && consumeRecoveryCode(userId, code);
    }

    private boolean consumeRecoveryCode(UUID userId, String code) {
        return recoveryRepository.consume(userId, tokens.hash(normalizeRecovery(code)), clock.instant()) == 1;
    }

    private String randomCode() {
        byte[] suffix = new byte[4];
        random.nextBytes(suffix);
        return "%05d-%05d-%s".formatted(random.nextInt(100000), random.nextInt(100000),
                java.util.HexFormat.of().formatHex(suffix));
    }

    private String normalizeRecovery(String code) { return code.strip().toLowerCase(java.util.Locale.ROOT); }

    public record MfaEnrollment(String secret, String enrollmentUri) { }
}
