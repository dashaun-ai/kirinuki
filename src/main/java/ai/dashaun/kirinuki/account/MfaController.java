package ai.dashaun.kirinuki.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class MfaController {
    private final MfaService mfaService;
    private final AccountUserDetailsService userDetailsService;
    private final AuthThrottleService throttle;
    private final java.time.Clock clock;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public MfaController(MfaService mfaService, AccountUserDetailsService userDetailsService,
            AuthThrottleService throttle, java.time.Clock clock) {
        this.mfaService = mfaService;
        this.userDetailsService = userDetailsService;
        this.throttle = throttle;
        this.clock = clock;
    }

    @GetMapping("/mfa")
    public String challenge(HttpServletRequest request) {
        return pendingChallenge(request) == null ? "redirect:/login" : "mfa";
    }

    @PostMapping("/mfa")
    public String verify(@RequestParam(defaultValue = "") String code, @RequestParam(defaultValue = "") String recoveryCode,
            HttpServletRequest request, HttpServletResponse response, Model model) {
        AccountAuthenticationSuccessHandler.MfaChallenge challenge = pendingChallenge(request);
        if (challenge == null) return "redirect:/login";
        if (!throttle.check("mfa", challenge.email(), request.getRemoteAddr()).isZero()) {
            model.addAttribute("error", "Too many attempts. Please wait before trying again.");
            return "mfa";
        }
        boolean valid = code.isBlank() ? mfaService.useRecoveryCode(challenge.userId(), recoveryCode)
                : mfaService.verify(challenge.userId(), code);
        if (!valid) {
            throttle.failed("mfa", challenge.email(), request.getRemoteAddr());
            model.addAttribute("error", "The code is invalid or has already been used.");
            return "mfa";
        }
        throttle.succeeded("mfa", challenge.email(), request.getRemoteAddr());
        AccountPrincipal principal = userDetailsService.loadUser(challenge.userId(), challenge.workspaceId());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        request.getSession().removeAttribute(AccountAuthenticationSuccessHandler.MFA_CHALLENGE);
        return "redirect:/studio";
    }

    private AccountAuthenticationSuccessHandler.MfaChallenge pendingChallenge(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return null;
        Object value = session.getAttribute(AccountAuthenticationSuccessHandler.MFA_CHALLENGE);
        if (value instanceof AccountAuthenticationSuccessHandler.MfaChallenge challenge
                && challenge.createdAt().isAfter(clock.instant().minusSeconds(300))) return challenge;
        session.removeAttribute(AccountAuthenticationSuccessHandler.MFA_CHALLENGE);
        return null;
    }
}
