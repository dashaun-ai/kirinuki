package ai.dashaun.kirinuki.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(prefix = "kirinuki.account", name = "mail-provider", havingValue = "LOG", matchIfMissing = true)
public class LoggingAccountMailer implements AccountMailer {
    private static final Logger log = LoggerFactory.getLogger(LoggingAccountMailer.class);

    @Override public void sendVerification(String email, String displayName, String url) { log(email, "verification", url); }
    @Override public void sendPasswordReset(String email, String displayName, String url) { log(email, "password reset", url); }
    @Override public void sendInvitation(String email, String workspaceName, String inviterName, String url) { log(email, "invitation", url); }
    private void log(String email, String kind, String url) {
        log.info("Account {} link for {}: {}", kind, email, url);
    }
}
