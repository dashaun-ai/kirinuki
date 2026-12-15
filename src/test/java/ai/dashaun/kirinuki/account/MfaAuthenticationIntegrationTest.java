package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

@ActiveProfiles({"test", "csrf"})
class MfaAuthenticationIntegrationTest extends AbstractIntegrationTest {
    @Autowired private WebApplicationContext context;
    @Autowired private MfaService mfa;
    @Autowired private AppUserRepository users;
    @MockitoBean private TotpService totp;
    private MockMvc mvc;

    @BeforeEach void setUp() { mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build(); }

    @Test
    void should_require_totp_after_a_valid_password_and_then_establish_the_session() throws Exception {
        enableMfa();
        var login = mvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD))
                .andExpect(redirectedUrl("/mfa")).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        org.assertj.core.api.Assertions.assertThat(session.getAttribute(AccountAuthenticationSuccessHandler.MFA_CHALLENGE))
                .isNotNull();
        mvc.perform(get("/mfa").session(session)).andExpect(status().isOk());
        mvc.perform(post("/mfa").session(session).with(csrf()).param("code", "123456"))
                .andExpect(redirectedUrl("/studio")).andExpect(authenticated().withUsername(TEST_EMAIL));
    }

    @Test
    void should_reject_basic_authentication_for_mfa_accounts() throws Exception {
        enableMfa();
        mvc.perform(get("/studio").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))).andExpect(status().isUnauthorized());
    }

    private void enableMfa() {
        when(totp.newSecret()).thenReturn("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        when(totp.enrollmentUri(anyString(), anyString())).thenReturn("otpauth://totp/test");
        when(totp.verify(anyString(), eq("123456"))).thenReturn(true);
        java.util.UUID userId = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().getId();
        mfa.beginEnrollment(userId);
        assertThat(mfa.enable(userId, "123456")).hasSize(10);
    }
}
