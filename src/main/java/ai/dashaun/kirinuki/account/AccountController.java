package ai.dashaun.kirinuki.account;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AccountController {
    private final AppUserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceService workspaceService;
    private final AccountLifecycleService lifecycleService;
    private final MfaService mfaService;
    private final AuthThrottleService throttle;

    public AccountController(AppUserRepository userRepository, WorkspaceRepository workspaceRepository,
            WorkspaceService workspaceService, AccountLifecycleService lifecycleService, MfaService mfaService,
            AuthThrottleService throttle) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.workspaceService = workspaceService;
        this.lifecycleService = lifecycleService;
        this.mfaService = mfaService;
        this.throttle = throttle;
    }

    @GetMapping("/account")
    public String account(@AuthenticationPrincipal AccountPrincipal principal, Model model) {
        populate(principal, model);
        return "account";
    }

    @PostMapping("/account/email/resend")
    public String resendVerification(@AuthenticationPrincipal AccountPrincipal principal, HttpServletRequest request) {
        if (!throttle.check("verification-email", principal.email(), request.getRemoteAddr()).isZero()) {
            return "redirect:/account?throttled";
        }
        try {
            lifecycleService.sendVerification(principal.userId());
            return "redirect:/account?sent";
        } finally {
            throttle.failed("verification-email", principal.email(), request.getRemoteAddr());
        }
    }

    @PostMapping("/account/workspaces/switch")
    public String switchWorkspace(@RequestParam java.util.UUID workspaceId) {
        workspaceService.switchWorkspace(workspaceId);
        return "redirect:/account?workspace";
    }

    @PostMapping("/account/invitations")
    public String invite(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String email,
            @RequestParam WorkspaceRole role, Model model, HttpServletRequest request) {
        if (!throttle.check("invitation-email", principal.email(), request.getRemoteAddr()).isZero()) {
            populate(principal, model);
            model.addAttribute("error", "Too many attempts. Please wait before trying again.");
            return "account";
        }
        try {
            workspaceService.invite(email, role);
            return "redirect:/account?invited";
        } catch (AccountActionException exception) {
            populate(principal, model);
            model.addAttribute("error", exception.getMessage());
            return "account";
        } finally {
            throttle.failed("invitation-email", principal.email(), request.getRemoteAddr());
        }
    }

    @GetMapping("/invitations/accept")
    public String invitation(@RequestParam String token, @AuthenticationPrincipal AccountPrincipal principal, Model model) {
        try {
            WorkspaceInvitation invitation = workspaceService.validInvitation(token);
            model.addAttribute("invitation", invitation);
            model.addAttribute("workspaceName", workspaceRepository.findById(invitation.getWorkspaceId())
                    .map(Workspace::getName).orElse("Workspace"));
            model.addAttribute("account", principal);
            return "invitation";
        } catch (AccountActionException exception) {
            model.addAttribute("error", exception.getMessage());
            return "invitation";
        }
    }

    @PostMapping("/invitations/accept")
    public String acceptInvitation(@RequestParam String token) {
        workspaceService.accept(token);
        return "redirect:/account?accepted";
    }

    @PostMapping("/account/mfa/setup")
    public String setupMfa(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String currentPassword,
            Model model, HttpServletRequest request) {
        if (!throttle.check("mfa-management", principal.email(), request.getRemoteAddr()).isZero()) {
            populate(principal, model);
            model.addAttribute("error", "Too many attempts. Please wait before trying again.");
            return "account";
        }
        try {
            MfaService.MfaEnrollment enrollment = mfaService.beginEnrollment(principal.userId(), currentPassword);
            throttle.succeeded("mfa-management", principal.email(), request.getRemoteAddr());
            populate(principal, model);
            model.addAttribute("enrollment", enrollment);
        } catch (AccountActionException exception) {
            throttle.failed("mfa-management", principal.email(), request.getRemoteAddr());
            populate(principal, model);
            model.addAttribute("error", exception.getMessage());
        }
        return "account";
    }

    @PostMapping("/account/mfa/enable")
    public String enableMfa(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String currentPassword,
            @RequestParam String code, Model model, HttpServletRequest request) {
        if (!throttle.check("mfa-management", principal.email(), request.getRemoteAddr()).isZero()) {
            populate(principal, model);
            model.addAttribute("error", "Too many attempts. Please wait before trying again.");
            return "account";
        }
        try {
            model.addAttribute("recoveryCodes", mfaService.enable(principal.userId(), currentPassword, code));
            throttle.succeeded("mfa-management", principal.email(), request.getRemoteAddr());
            AccountPrincipal refreshed = new AccountPrincipal(principal.userId(), principal.workspaceId(),
                    principal.displayName(), principal.workspaceName(), principal.email(), principal.passwordHash(),
                    principal.role(), principal.emailVerified(), true, principal.securityStamp());
            populate(refreshed, model);
        } catch (AccountActionException exception) {
            throttle.failed("mfa-management", principal.email(), request.getRemoteAddr());
            populate(principal, model);
            model.addAttribute("error", exception.getMessage());
        }
        return "account";
    }

    @PostMapping("/account/mfa/disable")
    public String disableMfa(@AuthenticationPrincipal AccountPrincipal principal, @RequestParam String credential,
            Model model, HttpServletRequest request) {
        if (!throttle.check("mfa-management", principal.email(), request.getRemoteAddr()).isZero()) {
            populate(principal, model);
            model.addAttribute("error", "Too many attempts. Please wait before trying again.");
            return "account";
        }
        try {
            mfaService.disable(principal.userId(), credential);
            throttle.succeeded("mfa-management", principal.email(), request.getRemoteAddr());
            return "redirect:/account?mfaDisabled";
        } catch (AccountActionException exception) {
            throttle.failed("mfa-management", principal.email(), request.getRemoteAddr());
            populate(principal, model);
            model.addAttribute("error", exception.getMessage());
            return "account";
        }
    }

    private void populate(AccountPrincipal principal, Model model) {
        AppUser user = userRepository.findById(principal.userId()).orElseThrow();
        model.addAttribute("account", principal);
        model.addAttribute("user", user);
        model.addAttribute("workspaces", workspaceService.workspaces());
        model.addAttribute("members", workspaceService.members().stream()
                .map(member -> new MemberView(workspaceService.emailFor(member.getUserId()), member.getRole())).toList());
        model.addAttribute("invitations", workspaceService.pendingInvitations());
        model.addAttribute("roles", new WorkspaceRole[]{WorkspaceRole.EDITOR, WorkspaceRole.VIEWER});
    }

    public record MemberView(String email, WorkspaceRole role) { }
}
