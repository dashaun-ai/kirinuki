package ai.dashaun.kirinuki.publish;

import jakarta.servlet.http.HttpSession;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ai.dashaun.kirinuki.account.AccountPrincipal;
import ai.dashaun.kirinuki.account.WorkspaceRole;

@Controller
public class SocialConnectionController {

    private final SocialConnectionService connections;

    public SocialConnectionController(SocialConnectionService connections) {
        this.connections = connections;
    }

    @GetMapping("/connections/social")
    public String index(@AuthenticationPrincipal AccountPrincipal account, Model model) {
        model.addAttribute("connections", connections.connections());
        model.addAttribute("owner", account.role() == WorkspaceRole.OWNER);
        model.addAttribute("callbackUrls", java.util.Arrays.stream(SocialPlatform.values()).collect(
                java.util.stream.Collectors.toMap(platform -> platform, connections::callbackUrl)));
        return "connections";
    }

    @GetMapping("/connections/social/{platform}/connect")
    public String connect(@PathVariable String platform, @AuthenticationPrincipal AccountPrincipal account,
            HttpSession session) {
        requireOwner(account);
        SocialPlatform socialPlatform = SocialPlatform.from(platform);
        return "redirect:" + connections.authorizationUrl(socialPlatform, session);
    }

    @GetMapping("/connections/social/{platform}/callback")
    public String callback(@PathVariable String platform, @AuthenticationPrincipal AccountPrincipal account,
            @RequestParam(required = false) String code, @RequestParam(required = false) String state, HttpSession session) {
        requireOwner(account);
        SocialPlatform socialPlatform = SocialPlatform.from(platform);
        connections.complete(socialPlatform, code, state, session);
        return "redirect:/connections/social?connected=" + socialPlatform.displayName();
    }

    private void requireOwner(AccountPrincipal account) {
        if (account.role() != WorkspaceRole.OWNER) {
            throw new org.springframework.security.access.AccessDeniedException("Only owners can manage social connections");
        }
    }

    @PostMapping("/connections/social/{platform}/disconnect")
    public String disconnect(@PathVariable String platform) {
        SocialPlatform socialPlatform = SocialPlatform.from(platform);
        connections.disconnect(socialPlatform);
        return "redirect:/connections/social?disconnected=" + socialPlatform.displayName();
    }

    @PostMapping("/connections/social/{platform}/auto-publish")
    public String autoPublish(@PathVariable String platform, @RequestParam boolean enabled) {
        SocialPlatform socialPlatform = SocialPlatform.from(platform);
        connections.autoPublish(socialPlatform, enabled);
        return "redirect:/connections/social?updated=" + socialPlatform.displayName();
    }
}
