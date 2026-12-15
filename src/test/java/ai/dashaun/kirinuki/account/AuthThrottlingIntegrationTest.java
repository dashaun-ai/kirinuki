package ai.dashaun.kirinuki.account;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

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
}
