package ai.dashaun.kirinuki.account;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "kirinuki.account")
public record AccountProperties(String baseUrl, String mailFrom, MailProvider mailProvider,
        Duration verificationTokenTtl, Duration resetTokenTtl, Duration invitationTtl,
        boolean requireVerifiedEmail, Throttle throttle) {

    public AccountProperties {
        baseUrl = baseUrl == null ? "http://localhost:8080" : baseUrl.replaceAll("/+$", "");
        mailFrom = mailFrom == null ? "Kirinuki <no-reply@localhost>" : mailFrom;
        mailProvider = mailProvider == null ? MailProvider.LOG : mailProvider;
        verificationTokenTtl = verificationTokenTtl == null ? Duration.ofHours(24) : verificationTokenTtl;
        resetTokenTtl = resetTokenTtl == null ? Duration.ofMinutes(30) : resetTokenTtl;
        invitationTtl = invitationTtl == null ? Duration.ofDays(7) : invitationTtl;
        throttle = throttle == null ? new Throttle(true, 5, Duration.ofMinutes(15)) : throttle;
    }

    public enum MailProvider { LOG, SMTP }
    public record Throttle(boolean enabled, int maxFailures, Duration lockout) {
        public Throttle {
            if (maxFailures < 1) maxFailures = 5;
            lockout = lockout == null ? Duration.ofMinutes(15) : lockout;
        }
    }
}
