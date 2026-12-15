package ai.dashaun.kirinuki.account;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FederatedAccountProvisioner {
    private final FederatedIdentityRepository identityRepository;
    private final AppUserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final AccountUserDetailsService userDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public FederatedAccountProvisioner(FederatedIdentityRepository identityRepository, AppUserRepository userRepository,
            WorkspaceRepository workspaceRepository, WorkspaceMembershipRepository membershipRepository,
            AccountUserDetailsService userDetailsService, PasswordEncoder passwordEncoder, Clock clock) {
        this.identityRepository = identityRepository;
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.userDetailsService = userDetailsService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public AccountPrincipal provision(String registrationId, OAuth2User oauthUser, OidcIdToken idToken,
            OidcUserInfo userInfo) {
        String subject = oauthUser.getName();
        if (subject == null || subject.isBlank()) throw failure("The identity provider did not return a subject.");
        var existing = identityRepository.findByRegistrationIdAndSubject(registrationId, subject);
        AppUser user;
        if (existing.isPresent()) {
            user = userRepository.findById(existing.get().getUserId()).orElseThrow();
        } else {
            String email = attribute(oauthUser, "email");
            boolean verified = Boolean.TRUE.equals(oauthUser.getAttribute("email_verified"));
            if (email == null || email.isBlank() || !verified) {
                throw failure("The identity provider must return a verified email address.");
            }
            String normalized = email.strip().toLowerCase(Locale.ROOT);
            user = userRepository.findByNormalizedEmail(normalized).orElseGet(() -> createUser(email, normalized, oauthUser));
            if (!user.isEmailVerified()) throw failure("Verify your Kirinuki email before linking single sign-on.");
            identityRepository.save(new FederatedIdentity(UUID.randomUUID(), registrationId, subject, user.getId(),
                    clock.instant()));
        }
        Map<String, Object> attributes = oauthUser.getAttributes();
        return userDetailsService.principalFor(user, user.getActiveWorkspaceId(),
                new AccountUserDetailsService.MapView(attributes, idToken, userInfo));
    }

    private AppUser createUser(String email, String normalized, OAuth2User oauthUser) {
        Instant now = clock.instant();
        String displayName = attribute(oauthUser, "name");
        if (displayName == null || displayName.isBlank()) displayName = normalized.split("@")[0];
        Workspace workspace = firstWorkspace(displayName + "'s workspace", now);
        AppUser user = new AppUser(UUID.randomUUID(), email.strip(), normalized,
                passwordEncoder.encode(UUID.randomUUID() + UUID.randomUUID().toString()), displayName.strip(), now,
                true, workspace.getId(), null, false, UUID.randomUUID());
        userRepository.saveAndFlush(user);
        membershipRepository.save(new WorkspaceMembership(UUID.randomUUID(), user.getId(), workspace.getId(),
                WorkspaceRole.OWNER, now));
        return user;
    }

    private Workspace firstWorkspace(String name, Instant now) {
        if (userRepository.count() == 0) {
            var legacy = workspaceRepository.findWithLockById(Workspace.LEGACY_WORKSPACE_ID);
            if (legacy.isPresent() && userRepository.count() == 0) {
                Workspace workspace = legacy.get();
                workspace.setName(name);
                return workspaceRepository.save(workspace);
            }
        }
        return workspaceRepository.save(new Workspace(UUID.randomUUID(), name, now));
    }

    private String attribute(OAuth2User user, String name) {
        Object value = user.getAttribute(name);
        return value instanceof String text ? text : null;
    }

    private OAuth2AuthenticationException failure(String message) {
        return new OAuth2AuthenticationException(new OAuth2Error("account_linking_failed"), message);
    }
}
