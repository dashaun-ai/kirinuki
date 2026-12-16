package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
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
@org.springframework.test.context.TestPropertySource(properties = "kirinuki.account.throttle.max-failures=2")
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
                .andExpect(redirectedUrl("/mfa"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);

        org.assertj.core.api.Assertions.assertThat(session.getAttribute(AccountAuthenticationSuccessHandler.MFA_CHALLENGE))
                .isNotNull();
        mvc.perform(get("/mfa").session(session)).andExpect(status().isOk());
        mvc.perform(get("/studio").session(session)).andExpect(redirectedUrl("/login"));
        mvc.perform(post("/mfa").session(session).with(csrf()).param("code", "123456"))
                .andExpect(redirectedUrl("/studio")).andExpect(authenticated().withUsername(TEST_EMAIL));
    }

    @Test
    void should_reject_basic_authentication_for_mfa_accounts() throws Exception {
        enableMfa();
        mvc.perform(get("/studio").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))).andExpect(status().isUnauthorized());
    }

    @Test
    void should_consume_a_recovery_code_only_once() {
        java.util.List<String> codes = enableMfa();
        java.util.UUID userId = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().getId();

        assertThat(mfa.useRecoveryCode(userId, codes.getFirst())).isTrue();
        assertThat(mfa.useRecoveryCode(userId, codes.getFirst())).isFalse();
    }

    @Test
    void should_require_the_current_password_for_mfa_enrollment() throws Exception {
        when(totp.newSecret()).thenReturn("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        when(totp.enrollmentUri(anyString(), anyString())).thenReturn("otpauth://totp/test");
        when(totp.verify(anyString(), eq("123456"))).thenReturn(true);

        mvc.perform(post("/account/mfa/setup").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .param("currentPassword", "wrong-password"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                        .attributeDoesNotExist("enrollment"));
        assertThat(users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().getMfaSecret()).isNull();

        mvc.perform(post("/account/mfa/setup").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .param("currentPassword", TEST_PASSWORD))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                        .attributeExists("enrollment"));

        mvc.perform(post("/account/mfa/enable").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .param("currentPassword", "wrong-password").param("code", "123456"))
                .andExpect(status().isOk());
        assertThat(users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().isMfaEnabled()).isFalse();

        mvc.perform(post("/account/mfa/enable").with(httpBasic(TEST_EMAIL, TEST_PASSWORD))
                        .param("currentPassword", TEST_PASSWORD).param("code", "123456"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                        .attributeExists("recoveryCodes"));
        assertThat(users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().isMfaEnabled()).isTrue();
    }

    @Test
    void should_throttle_attempts_to_disable_mfa() throws Exception {
        enableMfa();
        var login = mvc.perform(formLogin().user(TEST_EMAIL).password(TEST_PASSWORD)).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(post("/mfa").session(session).with(csrf()).param("code", "123456"))
                .andExpect(redirectedUrl("/studio"));

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/account/mfa/disable").session(session).with(csrf()).param("credential", "000000"))
                    .andExpect(status().isOk());
        }
        mvc.perform(post("/account/mfa/disable").session(session).with(csrf()).param("credential", "123456"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                        .attribute("error", "Too many attempts. Please wait before trying again."));

        assertThat(users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().isMfaEnabled()).isTrue();
    }

    private java.util.List<String> enableMfa() {
        when(totp.newSecret()).thenReturn("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
        when(totp.enrollmentUri(anyString(), anyString())).thenReturn("otpauth://totp/test");
        when(totp.verify(anyString(), eq("123456"))).thenReturn(true);
        java.util.UUID userId = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow().getId();
        mfa.beginEnrollment(userId, TEST_PASSWORD);
        java.util.List<String> codes = mfa.enable(userId, TEST_PASSWORD, "123456");
        assertThat(codes).hasSize(10);
        return codes;
    }
}
