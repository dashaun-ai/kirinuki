package ai.dashaun.kirinuki.account;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

public final class AccountPrincipal implements UserDetails, OidcUser {

    private final UUID userId;
    private final UUID workspaceId;
    private final String displayName;
    private final String workspaceName;
    private final String email;
    private final String passwordHash;
    private final WorkspaceRole role;
    private final boolean emailVerified;
    private final boolean mfaEnabled;
    private final UUID securityStamp;
    private final Map<String, Object> attributes;
    private final OidcIdToken idToken;
    private final OidcUserInfo userInfo;

    public AccountPrincipal(UUID userId, UUID workspaceId, String displayName, String workspaceName, String email,
            String passwordHash, WorkspaceRole role) {
        this(userId, workspaceId, displayName, workspaceName, email, passwordHash, role, true, false,
                UUID.randomUUID());
    }

    public AccountPrincipal(UUID userId, UUID workspaceId, String displayName, String workspaceName, String email,
            String passwordHash, WorkspaceRole role, boolean emailVerified, boolean mfaEnabled, UUID securityStamp) {
        this(userId, workspaceId, displayName, workspaceName, email, passwordHash, role, emailVerified, mfaEnabled,
                securityStamp, Map.of(), null, null);
    }

    public AccountPrincipal(UUID userId, UUID workspaceId, String displayName, String workspaceName, String email,
            String passwordHash, WorkspaceRole role, boolean emailVerified, boolean mfaEnabled, UUID securityStamp,
            Map<String, Object> attributes, OidcIdToken idToken, OidcUserInfo userInfo) {
        this.userId = userId;
        this.workspaceId = workspaceId;
        this.displayName = displayName;
        this.workspaceName = workspaceName;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.emailVerified = emailVerified;
        this.mfaEnabled = mfaEnabled;
        this.securityStamp = securityStamp;
        this.attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        this.idToken = idToken;
        this.userInfo = userInfo;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @Override
    public Map<String, Object> getClaims() {
        return attributes;
    }

    @Override
    public OidcUserInfo getUserInfo() {
        return userInfo;
    }

    @Override
    public OidcIdToken getIdToken() {
        return idToken;
    }

    @Override
    public String getName() {
        return userId.toString();
    }

    public UUID userId() { return userId; }
    public UUID workspaceId() { return workspaceId; }
    public String displayName() { return displayName; }
    public String workspaceName() { return workspaceName; }
    public String email() { return email; }
    public String passwordHash() { return passwordHash; }
    public WorkspaceRole role() { return role; }
    public boolean emailVerified() { return emailVerified; }
    public boolean mfaEnabled() { return mfaEnabled; }
    public UUID securityStamp() { return securityStamp; }
}
