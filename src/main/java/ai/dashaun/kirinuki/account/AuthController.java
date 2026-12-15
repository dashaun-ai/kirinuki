package ai.dashaun.kirinuki.account;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

@Controller
public class AuthController {

    private final AccountService accountService;

    public AuthController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping("/login")
    public String login(@AuthenticationPrincipal AccountPrincipal account) {
        return account == null ? "login" : "redirect:/studio";
    }

    @GetMapping("/signup")
    public String signup(@AuthenticationPrincipal AccountPrincipal account, Model model) {
        if (account != null) {
            return "redirect:/studio";
        }
        model.addAttribute("signupForm", new SignupForm());
        return "signup";
    }

    @PostMapping("/signup")
    public String createAccount(@Valid @ModelAttribute("signupForm") SignupForm form, BindingResult bindingResult,
            HttpServletRequest request, Model model) throws ServletException {
        if (bindingResult.hasErrors()) {
            return "signup";
        }
        try {
            accountService.signup(form);
        } catch (SignupException exception) {
            model.addAttribute("error", exception.getMessage());
            return "signup";
        }
        request.login(form.getEmail(), form.getPassword());
        return "redirect:/studio";
    }
}
