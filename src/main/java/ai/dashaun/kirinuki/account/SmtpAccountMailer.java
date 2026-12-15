package ai.dashaun.kirinuki.account;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(prefix = "kirinuki.account", name = "mail-provider", havingValue = "SMTP")
public class SmtpAccountMailer implements AccountMailer {
    private final JavaMailSender sender;
    private final AccountProperties properties;

    public SmtpAccountMailer(JavaMailSender sender, AccountProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    @Override public void sendVerification(String email, String displayName, String url) {
        send(email, "Verify your Kirinuki email", "Hello " + displayName + ",\n\nVerify your email address:\n" + url
                + "\n\nThis link expires in 24 hours. If you did not create this account, you can ignore this email.");
    }
    @Override public void sendPasswordReset(String email, String displayName, String url) {
        send(email, "Reset your Kirinuki password", "Hello " + displayName + ",\n\nReset your password:\n" + url
                + "\n\nThis link expires in 30 minutes. If you did not request this, you can ignore this email.");
    }
    @Override public void sendInvitation(String email, String workspaceName, String inviterName, String url) {
        send(email, "Join " + workspaceName + " on Kirinuki", inviterName + " invited you to join " + workspaceName
                + ".\n\nAccept the invitation:\n" + url + "\n\nThis invitation expires in 7 days.");
    }
    private void send(String email, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(email);
        message.setSubject(subject);
        message.setText(text);
        sender.send(message);
    }
}
