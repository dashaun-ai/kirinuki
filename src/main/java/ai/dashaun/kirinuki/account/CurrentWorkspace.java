package ai.dashaun.kirinuki.account;

import java.util.UUID;

import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CurrentWorkspace {

    public UUID id() {
        return account().workspaceId();
    }

    public AccountPrincipal account() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AccountPrincipal principal)) {
            throw new InsufficientAuthenticationException("An authenticated workspace is required");
        }
        return principal;
    }
}
