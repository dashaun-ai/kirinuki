package ai.dashaun.kirinuki.account;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkspaceService {
    private final CurrentWorkspace currentWorkspace;
    private final AppUserRepository userRepository;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceInvitationRepository invitationRepository;
    private final AccountUserDetailsService userDetailsService;
    private final AccountMailer mailer;
    private final SecureTokens tokens;
    private final AccountProperties properties;
    private final Clock clock;

    public WorkspaceService(CurrentWorkspace currentWorkspace, AppUserRepository userRepository,
            WorkspaceRepository workspaceRepository, WorkspaceMembershipRepository membershipRepository,
            WorkspaceInvitationRepository invitationRepository, AccountUserDetailsService userDetailsService,
            AccountMailer mailer, SecureTokens tokens, AccountProperties properties, Clock clock) {
        this.currentWorkspace = currentWorkspace;
        this.userRepository = userRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.userDetailsService = userDetailsService;
        this.mailer = mailer;
        this.tokens = tokens;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<WorkspaceSummary> workspaces() {
        AccountPrincipal current = currentWorkspace.account();
        return membershipRepository.findByUserIdOrderByCreatedAtAsc(current.userId()).stream().map(membership -> {
            Workspace workspace = workspaceRepository.findById(membership.getWorkspaceId()).orElseThrow();
            return new WorkspaceSummary(workspace.getId(), workspace.getName(), membership.getRole(),
                    workspace.getId().equals(current.workspaceId()));
        }).toList();
    }

    @Transactional(readOnly = true)
    public List<WorkspaceInvitation> pendingInvitations() {
        return invitationRepository.findByWorkspaceIdAndAcceptedAtIsNullOrderByCreatedAtDesc(currentWorkspace.id())
                .stream().filter(invite -> invite.getExpiresAt().isAfter(clock.instant())).toList();
    }

    @Transactional
    public void switchWorkspace(UUID workspaceId) {
        AccountPrincipal current = currentWorkspace.account();
        membershipRepository.findByUserIdAndWorkspaceId(current.userId(), workspaceId)
                .orElseThrow(() -> new AccessDeniedException("Workspace membership required"));
        AppUser user = userRepository.findById(current.userId()).orElseThrow();
        user.setActiveWorkspaceId(workspaceId);
        userRepository.saveAndFlush(user);
        AccountPrincipal refreshed = userDetailsService.loadUser(user.getId(), workspaceId);
        Authentication authentication = new UsernamePasswordAuthenticationToken(refreshed, null,
                refreshed.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    @Transactional
    public void invite(String email, WorkspaceRole role) {
        AccountPrincipal current = currentWorkspace.account();
        if (current.role() != WorkspaceRole.OWNER) throw new AccessDeniedException("Only owners can invite members");
        if (role == WorkspaceRole.OWNER) throw new AccountActionException("Invite members as editors or viewers.");
        String normalized = normalize(email);
        if (normalized.isBlank()) throw new AccountActionException("Enter a valid email address.");
        if (userRepository.findByNormalizedEmail(normalized).flatMap(user -> membershipRepository
                .findByUserIdAndWorkspaceId(user.getId(), current.workspaceId())).isPresent()) {
            throw new AccountActionException("This person is already a workspace member.");
        }
        Instant now = clock.instant();
        invitationRepository.findByWorkspaceIdAndNormalizedEmailAndAcceptedAtIsNull(current.workspaceId(), normalized)
                .forEach(existing -> existing.setAcceptedAt(now));
        String raw = tokens.create();
        invitationRepository.save(new WorkspaceInvitation(UUID.randomUUID(), current.workspaceId(), normalized, role,
                tokens.hash(raw), current.userId(), now.plus(properties.invitationTtl()), null, now));
        mailer.sendInvitation(normalized, current.workspaceName(), current.displayName(),
                properties.baseUrl() + "/invitations/accept?token=" + raw);
    }

    @Transactional(readOnly = true)
    public WorkspaceInvitation validInvitation(String raw) {
        if (raw == null || raw.isBlank()) throw new AccountActionException("This invitation is invalid or expired.");
        WorkspaceInvitation invitation = invitationRepository.findByTokenHash(tokens.hash(raw))
                .orElseThrow(() -> new AccountActionException("This invitation is invalid or expired."));
        if (invitation.getAcceptedAt() != null || !invitation.getExpiresAt().isAfter(clock.instant())) {
            throw new AccountActionException("This invitation is invalid or expired.");
        }
        return invitation;
    }

    @Transactional
    public void accept(String raw) {
        AccountPrincipal current = currentWorkspace.account();
        WorkspaceInvitation invitation = validInvitation(raw);
        if (!current.email().equals(invitation.getNormalizedEmail())) {
            throw new AccessDeniedException("Sign in with the invited email address");
        }
        if (invitationRepository.consume(invitation.getId(), clock.instant()) != 1) {
            throw new AccountActionException("This invitation is invalid or expired.");
        }
        if (membershipRepository.findByUserIdAndWorkspaceId(current.userId(), invitation.getWorkspaceId()).isEmpty()) {
            membershipRepository.save(new WorkspaceMembership(UUID.randomUUID(), current.userId(),
                    invitation.getWorkspaceId(), invitation.getRole(), clock.instant()));
        }
        switchWorkspace(invitation.getWorkspaceId());
    }

    @Transactional(readOnly = true)
    public List<WorkspaceMembership> members() {
        return membershipRepository.findByWorkspaceId(currentWorkspace.id());
    }

    public String emailFor(UUID userId) {
        return userRepository.findById(userId).map(AppUser::getEmail).orElse("Former member");
    }

    private String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }
}
