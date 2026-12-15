package ai.dashaun.kirinuki.account;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class AuthController {
    private final AccountService accountService;
    private final AccountLifecycleService lifecycleService;
    private final AccountProperties properties;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrations;

    public AuthController(AccountService accountService, AccountLifecycleService lifecycleService,
            AccountProperties properties, ObjectProvider<ClientRegistrationRepository> clientRegistrations) {
        this.accountService = accountService;
        this.lifecycleService = lifecycleService;
        this.properties = properties;
        this.clientRegistrations = clientRegistrations;
    }

    @GetMapping("/login")
    public String login(@AuthenticationPrincipal AccountPrincipal account, Model model) {
        if (clientRegistrations.getIfAvailable() instanceof InMemoryClientRegistrationRepository registrations) {
            java.util.List<String> providers = new java.util.ArrayList<>();
            registrations.forEach(registration -> providers.add(registration.getRegistrationId()));
            model.addAttribute("ssoProviders", providers);
        }
        return account == null ? "login" : "redirect:/studio";
    }

    @GetMapping("/signup")
    public String signup(@AuthenticationPrincipal AccountPrincipal account, Model model) {
        if (account != null) return "redirect:/studio";
        model.addAttribute("signupForm", new SignupForm());
        return "signup";
    }

    @PostMapping("/signup")
    public String createAccount(@Valid @ModelAttribute("signupForm") SignupForm form, BindingResult bindingResult,
            HttpServletRequest request, Model model) throws ServletException {
        if (bindingResult.hasErrors()) return "signup";
        AccountRegistration registration;
        try {
            registration = accountService.signup(form);
        } catch (SignupException exception) {
            model.addAttribute("error", exception.getMessage());
            return "signup";
        }
        try {
            lifecycleService.sendVerification(registration.userId());
        } catch (org.springframework.mail.MailException exception) {
            org.slf4j.LoggerFactory.getLogger(AuthController.class).error("Could not send verification email", exception);
        }
        if (properties.requireVerifiedEmail()) return "redirect:/login?verification";
        request.login(form.getEmail(), form.getPassword());
        return "redirect:/studio";
    }

    @PostMapping("/forgot-password")
    public String forgotPassword(@RequestParam String email) {
        try {
            lifecycleService.requestPasswordReset(email);
        } catch (org.springframework.mail.MailException exception) {
            org.slf4j.LoggerFactory.getLogger(AuthController.class).error("Could not send password reset email", exception);
        }
        return "redirect:/forgot-password?sent";
    }

    @GetMapping("/forgot-password")
    public String forgotPassword() { return "forgot-password"; }

    @GetMapping("/reset-password")
    public String resetPassword(@RequestParam(required = false) String token, Model model) {
        if (!lifecycleService.isValidPasswordResetToken(token)) {
            model.addAttribute("invalid", true);
        }
        PasswordResetForm form = new PasswordResetForm();
        form.setToken(token);
        model.addAttribute("passwordResetForm", form);
        return "reset-password";
    }

    @PostMapping("/reset-password")
    public String resetPassword(@Valid @ModelAttribute("passwordResetForm") PasswordResetForm form,
            BindingResult bindingResult, Model model) {
        if (!bindingResult.hasErrors()) {
            try {
                lifecycleService.resetPassword(form);
                return "redirect:/login?reset";
            } catch (AccountActionException exception) {
                model.addAttribute("error", exception.getMessage());
            }
        }
        return "reset-password";
    }

    @GetMapping("/verify-email")
    public String verifyEmail(@RequestParam(required = false) String token, Model model) {
        try {
            lifecycleService.verifyEmail(token);
            model.addAttribute("verified", true);
        } catch (AccountActionException exception) {
            model.addAttribute("error", exception.getMessage());
        }
        return "verify-email";
    }
}
