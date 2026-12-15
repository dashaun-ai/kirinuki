package ai.dashaun.kirinuki.account;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class ViewerAuthorizationIntegrationTest extends AbstractIntegrationTest {
    @Autowired private WebApplicationContext context;
    @Autowired private WorkspaceMembershipRepository memberships;
    @Autowired private WorkspaceService workspaces;
    @Autowired private AccountUserDetailsService userDetails;
    private MockMvc mvc;

    @BeforeEach void setUp() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test
    void should_allow_reading_but_reject_video_mutations_for_viewers() throws Exception {
        AccountRegistration viewer = registerAccount("viewer@example.com", "viewer-long-password", "Viewer workspace");
        authenticate(TEST_EMAIL);
        UUID shared = ((AccountPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal()).workspaceId();
        memberships.save(new WorkspaceMembership(UUID.randomUUID(), viewer.userId(), shared, WorkspaceRole.VIEWER,
                Instant.now()));
        authenticate("viewer@example.com");
        workspaces.switchWorkspace(shared);
        SecurityContextHolder.clearContext();

        mvc.perform(get("/studio").with(httpBasic("viewer@example.com", "viewer-long-password")))
                .andExpect(status().isOk());
        mvc.perform(post("/ingest").with(httpBasic("viewer@example.com", "viewer-long-password"))
                        .param("url", "https://youtu.be/dQw4w9WgXcQ")).andExpect(status().isForbidden());
        mvc.perform(delete("/videos/{id}", UUID.randomUUID())
                        .with(httpBasic("viewer@example.com", "viewer-long-password"))).andExpect(status().isForbidden());
    }

    private void authenticate(String email) {
        AccountPrincipal principal = (AccountPrincipal) userDetails.loadUserByUsername(email);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null,
                principal.getAuthorities()));
    }
}
