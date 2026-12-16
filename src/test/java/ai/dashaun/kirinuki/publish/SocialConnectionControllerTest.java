package ai.dashaun.kirinuki.publish;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;

import ai.dashaun.kirinuki.account.AccountPrincipal;
import ai.dashaun.kirinuki.account.WorkspaceRole;

class SocialConnectionControllerTest {

    private final SocialConnectionService connections = mock(SocialConnectionService.class);
    private final SocialConnectionController controller = new SocialConnectionController(connections);

    @Test
    void editors_cannot_start_or_complete_oauth_connection_management() {
        AccountPrincipal editor = account(WorkspaceRole.EDITOR);
        MockHttpSession session = new MockHttpSession();

        assertThatThrownBy(() -> controller.connect("youtube", editor, session))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.callback("youtube", editor, "code", "state", session))
                .isInstanceOf(AccessDeniedException.class);

        verify(connections, never()).authorizationUrl(any(), any());
        verify(connections, never()).complete(any(), any(), any(), any());
    }

    private AccountPrincipal account(WorkspaceRole role) {
        return new AccountPrincipal(UUID.randomUUID(), UUID.randomUUID(), "Editor", "Workspace", "editor@example.com",
                "hash", role);
    }

    private static <T> T any() {
        return org.mockito.ArgumentMatchers.any();
    }
}
