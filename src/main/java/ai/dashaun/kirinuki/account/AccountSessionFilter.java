package ai.dashaun.kirinuki.account;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AccountSessionFilter extends OncePerRequestFilter {
    private final AppUserRepository userRepository;

    public AccountSessionFilter(AppUserRepository userRepository) { this.userRepository = userRepository; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (principal.mfaEnabled() && authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
                SecurityContextHolder.clearContext();
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "MFA accounts require an interactive session");
                return;
            }
            boolean valid = userRepository.findById(principal.userId())
                    .map(user -> user.getSecurityStamp().equals(principal.securityStamp())).orElse(false);
            if (!valid) {
                SecurityContextHolder.clearContext();
                if (request.getSession(false) != null) request.getSession(false).invalidate();
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Session expired");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
