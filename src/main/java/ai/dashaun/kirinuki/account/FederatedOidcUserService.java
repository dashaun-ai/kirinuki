package ai.dashaun.kirinuki.account;

import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

@Service
public class FederatedOidcUserService extends OidcUserService {
    private final FederatedAccountProvisioner provisioner;

    public FederatedOidcUserService(FederatedAccountProvisioner provisioner) { this.provisioner = provisioner; }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser user = super.loadUser(userRequest);
        return provisioner.provision(userRequest.getClientRegistration().getRegistrationId(), user,
                user.getIdToken(), user.getUserInfo());
    }
}
