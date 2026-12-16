package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class WorkspaceManagementIntegrationTest extends AbstractIntegrationTest {
    @Autowired private WorkspaceService workspaces;
    @Autowired private AppUserRepository users;
    @Autowired private AccountUserDetailsService userDetails;
    @Autowired private WorkspaceMembershipRepository memberships;
    @Autowired private WorkspaceInvitationRepository invitations;
    @MockitoBean private AccountMailer mailer;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void should_consume_an_invitation_atomically() {
        authenticate(TEST_EMAIL);
        workspaces.invite("pending@example.com", WorkspaceRole.VIEWER);
        WorkspaceInvitation invitation = invitations
                .findByWorkspaceIdAndNormalizedEmailAndAcceptedAtIsNull(current().workspaceId(), "pending@example.com")
                .getFirst();
        java.time.Instant now = java.time.Instant.now();

        assertThat(invitations.consume(invitation.getId(), now)).isEqualTo(1);
        assertThat(invitations.consume(invitation.getId(), now)).isZero();
    }

    @Test
    void should_invite_accept_and_switch_between_workspaces() {
        authenticate(TEST_EMAIL);
        AccountRegistration owner = new AccountRegistration(current().userId(), current().workspaceId(), TEST_EMAIL);
        workspaces.invite("teammate@example.com", WorkspaceRole.EDITOR);
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendInvitation(eq("teammate@example.com"), eq("Test workspace"), org.mockito.ArgumentMatchers.anyString(),
                url.capture());
        String token = url.getValue().split("token=")[1];

        registerAccount("teammate@example.com", "another-long-password", "Teammate workspace");
        authenticate("teammate@example.com");
        java.util.UUID originalWorkspace = current().workspaceId();
        workspaces.accept(token);

        assertThat(current().workspaceId()).isEqualTo(owner.workspaceId());
        assertThat(current().role()).isEqualTo(WorkspaceRole.EDITOR);
        assertThat(memberships.findByUserIdOrderByCreatedAtAsc(current().userId())).hasSize(2);
        workspaces.switchWorkspace(originalWorkspace);
        assertThat(current().workspaceId()).isEqualTo(originalWorkspace);
        assertThat(users.findByNormalizedEmail("teammate@example.com").orElseThrow().getActiveWorkspaceId())
                .isEqualTo(originalWorkspace);
        assertThatExceptionOfType(AccountActionException.class).isThrownBy(() -> workspaces.accept(token));
    }

    @Test
    void should_not_allow_accepting_an_invitation_for_another_email() {
        authenticate(TEST_EMAIL);
        workspaces.invite("invited@example.com", WorkspaceRole.VIEWER);
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendInvitation(eq("invited@example.com"), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), url.capture());
        registerAccount("other@example.com", "another-long-password", "Other workspace");
        authenticate("other@example.com");

        assertThatExceptionOfType(AccessDeniedException.class)
                .isThrownBy(() -> workspaces.accept(url.getValue().split("token=")[1]));
    }

    @Test
    void should_only_allow_owners_to_invite() {
        AccountRegistration member = registerAccount("member@example.com", "another-long-password", "Member workspace");
        authenticate(TEST_EMAIL);
        java.util.UUID sharedWorkspace = current().workspaceId();
        memberships.save(new WorkspaceMembership(java.util.UUID.randomUUID(), member.userId(), sharedWorkspace,
                WorkspaceRole.VIEWER, java.time.Instant.now()));
        authenticate("member@example.com");
        workspaces.switchWorkspace(sharedWorkspace);

        assertThatExceptionOfType(AccessDeniedException.class)
                .isThrownBy(() -> workspaces.invite("new@example.com", WorkspaceRole.EDITOR));
    }

    private void authenticate(String email) {
        AccountPrincipal principal = (AccountPrincipal) userDetails.loadUserByUsername(email);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                principal.getAuthorities()));
    }

    private AccountPrincipal current() { return (AccountPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal(); }
}
