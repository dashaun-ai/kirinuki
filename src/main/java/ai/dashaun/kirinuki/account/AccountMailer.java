package ai.dashaun.kirinuki.account;

public interface AccountMailer {
    void sendVerification(String email, String displayName, String url);
    void sendPasswordReset(String email, String displayName, String url);
    void sendInvitation(String email, String workspaceName, String inviterName, String url);
}
