package ai.dashaun.kirinuki.account;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AppUserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AccountService(AppUserRepository userRepository, WorkspaceRepository workspaceRepository,
            WorkspaceMembershipRepository membershipRepository, PasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public AccountRegistration signup(SignupForm form) {
        String email = normalize(form.getEmail());
        validatePassword(form.getPassword(), form.getConfirmPassword());
        if (userRepository.existsByNormalizedEmail(email)) {
            throw new SignupException("An account already exists for this email");
        }
        Instant now = clock.instant();
        Workspace workspace = workspaceFor(form.getWorkspaceName().strip(), now);
        AppUser user = new AppUser(UUID.randomUUID(), form.getEmail().strip(), email,
                passwordEncoder.encode(form.getPassword()), form.getDisplayName().strip(), now);
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            throw new SignupException("An account already exists for this email");
        }
        membershipRepository.save(new WorkspaceMembership(UUID.randomUUID(), user.getId(), workspace.getId(),
                WorkspaceRole.OWNER, now));
        user.setActiveWorkspaceId(workspace.getId());
        return new AccountRegistration(user.getId(), workspace.getId(), email);
    }

    private Workspace workspaceFor(String name, Instant now) {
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

    private void validatePassword(String password, String confirmation) {
        if (password == null || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new SignupException("Password must be at least 12 characters and at most 72 UTF-8 bytes");
        }
        if (!Objects.equals(password, confirmation)) {
            throw new SignupException("Passwords do not match");
        }
    }

    private String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }
}
