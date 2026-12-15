package ai.dashaun.kirinuki.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import ai.dashaun.kirinuki.AbstractIntegrationTest;

class FederatedAccountIntegrationTest extends AbstractIntegrationTest {
    @Autowired private FederatedAccountProvisioner provisioner;
    @Autowired private FederatedIdentityRepository identities;
    @Autowired private AppUserRepository users;

    @Test
    void should_create_then_reuse_a_verified_federated_account() {
        DefaultOAuth2User oauth = oauth("federated@example.com", true);
        AccountPrincipal first = provisioner.provision("corporate", oauth, null, null);
        AccountPrincipal second = provisioner.provision("corporate", oauth, null, null);

        assertThat(first.userId()).isEqualTo(second.userId());
        assertThat(first.workspaceId()).isEqualTo(second.workspaceId());
        assertThat(first.emailVerified()).isTrue();
        assertThat(identities.count()).isEqualTo(1);
    }

    @Test
    void should_link_an_existing_verified_local_account_without_duplicating_it() {
        AppUser local = users.findByNormalizedEmail(TEST_EMAIL).orElseThrow();
        local.setEmailVerified(true);
        users.save(local);

        AccountPrincipal linked = provisioner.provision("corporate", oauth(TEST_EMAIL, true), null, null);

        assertThat(linked.userId()).isEqualTo(local.getId());
        assertThat(users.count()).isEqualTo(1);
        assertThat(identities.count()).isEqualTo(1);
    }

    @Test
    void should_reject_unverified_provider_emails() {
        assertThatExceptionOfType(OAuth2AuthenticationException.class)
                .isThrownBy(() -> provisioner.provision("corporate", oauth("federated@example.com", false), null, null));
        assertThat(identities.count()).isZero();
    }

    private DefaultOAuth2User oauth(String email, boolean verified) {
        return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OIDC_USER")),
                Map.of("sub", "subject-42", "email", email, "email_verified", verified,
                        "name", "Federated Creator"), "sub");
    }
}
