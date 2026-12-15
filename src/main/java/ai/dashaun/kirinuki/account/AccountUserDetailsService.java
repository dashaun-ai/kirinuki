package ai.dashaun.kirinuki.account;

import java.util.Locale;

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

    public AccountUserDetailsService(AppUserRepository userRepository,
            WorkspaceMembershipRepository membershipRepository, WorkspaceRepository workspaceRepository) {
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.workspaceRepository = workspaceRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        String email = username.strip().toLowerCase(Locale.ROOT);
        AppUser user = userRepository.findByNormalizedEmail(email)
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
        var memberships = membershipRepository.findByUserId(user.getId());
        if (memberships.size() != 1) {
            throw new UsernameNotFoundException("Account does not have exactly one active workspace");
        }
        WorkspaceMembership membership = memberships.getFirst();
        Workspace workspace = workspaceRepository.findById(membership.getWorkspaceId())
                .orElseThrow(() -> new UsernameNotFoundException("Account workspace not found"));
        return new AccountPrincipal(user.getId(), workspace.getId(), user.getDisplayName(), workspace.getName(),
                user.getNormalizedEmail(), user.getPasswordHash(), membership.getRole());
    }
}
