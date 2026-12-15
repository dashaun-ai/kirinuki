package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AccountServiceTest {

    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final WorkspaceRepository workspaceRepository = mock(WorkspaceRepository.class);
    private final WorkspaceMembershipRepository membershipRepository = mock(WorkspaceMembershipRepository.class);
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC);
    private final AccountService accountService = new AccountService(userRepository, workspaceRepository,
            membershipRepository, passwordEncoder, clock);

    @Test
    void should_create_the_first_account_as_owner_of_the_legacy_workspace() {
        Workspace legacy = new Workspace(Workspace.LEGACY_WORKSPACE_ID, "Kirinuki workspace", clock.instant());
        when(workspaceRepository.findWithLockById(Workspace.LEGACY_WORKSPACE_ID)).thenReturn(Optional.of(legacy));
        when(workspaceRepository.save(any(Workspace.class))).thenAnswer(call -> call.getArgument(0));
        when(userRepository.saveAndFlush(any(AppUser.class))).thenAnswer(call -> call.getArgument(0));

        AccountRegistration registration = accountService.signup(form("Owner@Example.com", "correct-horse-42",
                "correct-horse-42"));

        assertThat(registration.workspaceId()).isEqualTo(Workspace.LEGACY_WORKSPACE_ID);
        assertThat(registration.email()).isEqualTo("owner@example.com");
        assertThat(legacy.getName()).isEqualTo("Test workspace");
        ArgumentCaptor<AppUser> user = ArgumentCaptor.forClass(AppUser.class);
        verify(userRepository).saveAndFlush(user.capture());
        assertThat(user.getValue().getNormalizedEmail()).isEqualTo("owner@example.com");
        assertThat(user.getValue().getPasswordHash()).isNotEqualTo("correct-horse-42");
        assertThat(passwordEncoder.matches("correct-horse-42", user.getValue().getPasswordHash())).isTrue();
        ArgumentCaptor<WorkspaceMembership> membership = ArgumentCaptor.forClass(WorkspaceMembership.class);
        verify(membershipRepository).save(membership.capture());
        assertThat(membership.getValue().getRole()).isEqualTo(WorkspaceRole.OWNER);
        assertThat(membership.getValue().getWorkspaceId()).isEqualTo(Workspace.LEGACY_WORKSPACE_ID);
    }

    @Test
    void should_create_an_independent_workspace_for_every_later_signup() {
        when(userRepository.count()).thenReturn(1L);
        when(workspaceRepository.save(any(Workspace.class))).thenAnswer(call -> call.getArgument(0));
        when(userRepository.saveAndFlush(any(AppUser.class))).thenAnswer(call -> call.getArgument(0));

        AccountRegistration registration = accountService.signup(form("second@example.com", "correct-horse-42",
                "correct-horse-42"));

        assertThat(registration.workspaceId()).isNotEqualTo(Workspace.LEGACY_WORKSPACE_ID);
        verify(workspaceRepository, never()).findWithLockById(any());
    }

    @Test
    void should_reject_a_duplicate_email_without_creating_workspace_data() {
        when(userRepository.existsByNormalizedEmail("owner@example.com")).thenReturn(true);

        assertThatExceptionOfType(SignupException.class)
                .isThrownBy(() -> accountService.signup(form("Owner@Example.com", "correct-horse-42",
                        "correct-horse-42")))
                .withMessageContaining("already exists");
        verify(workspaceRepository, never()).save(any());
    }

    @Test
    void should_reject_passwords_that_do_not_match() {
        assertThatExceptionOfType(SignupException.class)
                .isThrownBy(() -> accountService.signup(form("owner@example.com", "correct-horse-42",
                        "different-password")))
                .withMessageContaining("do not match");
    }

    @Test
    void should_reject_short_passwords() {
        assertThatExceptionOfType(SignupException.class)
                .isThrownBy(() -> accountService.signup(form("owner@example.com", "short", "short")))
                .withMessageContaining("at least 12");
    }

    @Test
    void should_translate_a_concurrent_duplicate_email_without_reading_a_failed_transaction() {
        when(userRepository.count()).thenReturn(1L);
        when(workspaceRepository.save(any(Workspace.class))).thenAnswer(call -> call.getArgument(0));
        when(userRepository.saveAndFlush(any(AppUser.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate key"));

        assertThatExceptionOfType(SignupException.class)
                .isThrownBy(() -> accountService.signup(form("owner@example.com", "correct-horse-42",
                        "correct-horse-42")))
                .withMessageContaining("already exists");
        verify(userRepository, org.mockito.Mockito.times(1)).existsByNormalizedEmail("owner@example.com");
    }

    private SignupForm form(String email, String password, String confirmation) {
        SignupForm form = new SignupForm();
        form.setDisplayName("Test Owner");
        form.setEmail(email);
        form.setPassword(password);
        form.setConfirmPassword(confirmation);
        form.setWorkspaceName("Test workspace");
        return form;
    }
}
