package ai.dashaun.kirinuki.account;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountUserDetailsService implements UserDetailsService {

    private final AppUserRepository userRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceRepository workspaceRepository;
    private final boolean requireVerifiedEmail;

    public AccountUserDetailsService(AppUserRepository userRepository,
            WorkspaceMembershipRepository membershipRepository, WorkspaceRepository workspaceRepository,
            @Value("${kirinuki.account.require-verified-email:false}") boolean requireVerifiedEmail) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.workspaceRepository = workspaceRepository;
        this.requireVerifiedEmail = requireVerifiedEmail;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AppUser user = userRepository.findByNormalizedEmail(normalize(username))
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
        if (requireVerifiedEmail && !user.isEmailVerified()) {
            throw new org.springframework.security.authentication.DisabledException("Email verification required");
        }
        return principalFor(user, user.getActiveWorkspaceId(), MapView.empty());
    }

    @Transactional(readOnly = true)
    public AccountPrincipal loadUser(UUID userId, UUID workspaceId) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
        return principalFor(user, workspaceId, MapView.empty());
    }

    AccountPrincipal principalFor(AppUser user, UUID requestedWorkspaceId, MapView federation) {
        List<WorkspaceMembership> memberships = membershipRepository.findByUserIdOrderByCreatedAtAsc(user.getId());
        if (memberships.isEmpty()) {
            throw new UsernameNotFoundException("Account has no workspace");
        }
        WorkspaceMembership membership = memberships.stream()
                .filter(candidate -> candidate.getWorkspaceId().equals(requestedWorkspaceId))
                .findFirst().orElse(memberships.getFirst());
        Workspace workspace = workspaceRepository.findById(membership.getWorkspaceId())
                .orElseThrow(() -> new UsernameNotFoundException("Account workspace not found"));
        return new AccountPrincipal(user.getId(), workspace.getId(), user.getDisplayName(), workspace.getName(),
                user.getNormalizedEmail(), user.getPasswordHash(), membership.getRole(), user.isEmailVerified(),
                user.isMfaEnabled(), user.getSecurityStamp(), federation.attributes(), federation.idToken(),
                federation.userInfo());
    }

    private String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    record MapView(java.util.Map<String, Object> attributes,
            org.springframework.security.oauth2.core.oidc.OidcIdToken idToken,
            org.springframework.security.oauth2.core.oidc.OidcUserInfo userInfo) {
        static MapView empty() { return new MapView(java.util.Map.of(), null, null); }
    }
}
