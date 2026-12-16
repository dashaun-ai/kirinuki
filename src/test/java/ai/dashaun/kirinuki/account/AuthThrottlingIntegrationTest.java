package ai.dashaun.kirinuki.account;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

@ActiveProfiles({"test", "csrf"})
@TestPropertySource(properties = "kirinuki.account.throttle.max-failures=2")
class AuthThrottlingIntegrationTest extends AbstractIntegrationTest {
    @Autowired private WebApplicationContext context;
    @Autowired private AuthThrottleRepository throttles;
    private MockMvc mvc;

    @BeforeEach void setUp() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test
    void should_lock_repeated_login_failures_without_leaking_account_existence() throws Exception {
        mvc.perform(formLogin().user(TEST_EMAIL).password("wrong-password")).andExpect(redirectedUrl("/login?error"));
        mvc.perform(formLogin().user(TEST_EMAIL).password("wrong-password")).andExpect(redirectedUrl("/login?error"));
        org.assertj.core.api.Assertions.assertThat(throttles.findAll()).singleElement()
                .satisfies(value -> org.assertj.core.api.Assertions.assertThat(value.getLockedUntil()).isNotNull());
        mvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD)).andExpect(redirectedUrl("/login?locked"));
    }

    @Test
    void should_throttle_verification_email_resends() throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/account/email/resend").with(httpBasic(TEST_EMAIL, TEST_PASSWORD)))
                    .andExpect(redirectedUrl("/account?sent"));
        }

        mvc.perform(post("/account/email/resend").with(httpBasic(TEST_EMAIL, TEST_PASSWORD)))
                .andExpect(redirectedUrl("/account?throttled"));
    }

    @Test
    void should_throttle_invitation_emails() throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/account/invitations").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                            .param("email", "person" + attempt + "@example.com").param("role", "VIEWER"))
                    .andExpect(redirectedUrl("/account?invited"));
        }

        mvc.perform(post("/account/invitations").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .param("email", "third@example.com").param("role", "VIEWER"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("error", "Too many attempts. Please wait before trying again."));
    }
}
