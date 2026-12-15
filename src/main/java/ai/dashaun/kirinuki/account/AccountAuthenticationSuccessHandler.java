package ai.dashaun.kirinuki.account;

import java.io.IOException;
import java.util.UUID;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

@Component
public class AccountAuthenticationSuccessHandler implements AuthenticationSuccessHandler {
    public static final String MFA_CHALLENGE = "kirinuki.mfa.challenge";
    private final AuthThrottleService throttle;

    public AccountAuthenticationSuccessHandler(AuthThrottleService throttle) { this.throttle = throttle; }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException, ServletException {
        AccountPrincipal principal = (AccountPrincipal) authentication.getPrincipal();
        throttle.succeeded("login", principal.email(), request.getRemoteAddr());
        if (principal.mfaEnabled()) {
            request.getSession().setAttribute(MFA_CHALLENGE, new MfaChallenge(principal.userId(), principal.workspaceId(),
                    principal.email(), java.time.Instant.now()));
            SecurityContextHolder.clearContext();
            response.sendRedirect(request.getContextPath() + "/mfa");
            return;
        }
        response.sendRedirect(request.getContextPath() + "/studio");
    }

    public record MfaChallenge(UUID userId, UUID workspaceId, String email, java.time.Instant createdAt)
            implements java.io.Serializable { }
}
