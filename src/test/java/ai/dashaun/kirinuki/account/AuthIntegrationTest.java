package ai.dashaun.kirinuki.account;

import static ai.dashaun.kirinuki.AbstractIntegrationTest.TEST_EMAIL;
import static ai.dashaun.kirinuki.AbstractIntegrationTest.TEST_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

@ActiveProfiles({"test", "csrf"})
class AuthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private AppUserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void should_render_public_landing_and_account_pages() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Long stories.")));
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sign in to your studio")));
        mockMvc.perform(get("/signup"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("signupForm"));
    }

    @Test
    void should_render_recovery_and_account_settings_pages() throws Exception {
        mockMvc.perform(get("/forgot-password")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Reset your password")));
        mockMvc.perform(get("/reset-password").param("token", "invalid")).andExpect(status().isOk())
                .andExpect(content().string(containsString("invalid or has expired")));
        mockMvc.perform(get("/invitations/accept").param("token", "invalid")).andExpect(status().isOk())
                .andExpect(content().string(containsString("Invitation unavailable")));
        mockMvc.perform(get("/account").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))).andExpect(status().isOk())
                .andExpect(content().string(containsString("Settings &amp; security")))
                .andExpect(content().string(containsString("Two-factor authentication")));
    }

    @Test
    void should_redirect_anonymous_users_from_the_studio_to_login() throws Exception {
        mockMvc.perform(get("/studio"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void should_sign_up_and_authenticate_a_new_account() throws Exception {
        mockMvc.perform(post("/signup")
                        .with(csrf())
                        .param("displayName", "New Creator")
                        .param("email", "New@Example.com")
                        .param("password", "a-long-password-42")
                        .param("confirmPassword", "a-long-password-42")
                        .param("workspaceName", "New workspace"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/studio"))
                .andExpect(authenticated().withUsername("new@example.com"));

        assertThatAccountExists("new@example.com");
    }

    @Test
    void should_return_signup_errors_without_creating_duplicate_accounts() throws Exception {
        mockMvc.perform(post("/signup")
                        .with(csrf())
                        .param("displayName", "Duplicate")
                        .param("email", TEST_EMAIL.toUpperCase())
                        .param("password", "a-long-password-42")
                        .param("confirmPassword", "a-long-password-42")
                        .param("workspaceName", "Duplicate workspace"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("An account already exists")));

        assertThat(userRepository.count()).isEqualTo(1);
    }

    @Test
    void should_authenticate_with_the_real_email_and_password() throws Exception {
        mockMvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD))
                .andExpect(authenticated().withUsername(TEST_EMAIL))
                .andExpect(redirectedUrl("/studio"));
    }

    @Test
    void should_reject_an_invalid_password() throws Exception {
        mockMvc.perform(formLogin().user(TEST_EMAIL).password("wrong-password"))
                .andExpect(unauthenticated())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void should_logout_and_invalidate_the_security_context() throws Exception {
        var login = mockMvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD))
                .andExpect(authenticated().withUsername(TEST_EMAIL))
                .andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) login.getRequest().getSession(false);

        mockMvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?logout"))
                .andExpect(unauthenticated());
    }

    @Test
    void should_reject_session_state_changing_requests_without_csrf() throws Exception {
        var login = mockMvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD)).andReturn();
        var session = (org.springframework.mock.web.MockHttpSession) login.getRequest().getSession(false);

        mockMvc.perform(post("/videos")
                        .session(session)
                        .contentType("application/json")
                        .content("{\"url\":\"not-a-youtube-url\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void should_allow_basic_api_requests_to_reach_normal_validation_without_browser_csrf() throws Exception {
        mockMvc.perform(post("/videos")
                        .with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .contentType("application/json")
                        .content("{\"url\":\"not-a-youtube-url\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void should_rotate_the_session_when_signup_authenticates_a_new_account() throws Exception {
        var existing = new org.springframework.mock.web.MockHttpSession();
        String originalId = existing.getId();

        var result = mockMvc.perform(post("/signup")
                        .session(existing)
                        .with(csrf())
                        .param("displayName", "New Creator")
                        .param("email", "new@example.com")
                        .param("password", "a-long-password-42")
                        .param("confirmPassword", "a-long-password-42")
                        .param("workspaceName", "New workspace"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/studio"))
                .andExpect(authenticated().withUsername("new@example.com"))
                .andReturn();

        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(originalId);
    }

    private void assertThatAccountExists(String email) {
        org.assertj.core.api.Assertions.assertThat(userRepository.findByNormalizedEmail(email)).isPresent();
    }
}
