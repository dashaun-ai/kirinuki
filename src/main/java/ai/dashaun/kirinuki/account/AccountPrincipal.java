package ai.dashaun.kirinuki.account;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

public final class AccountPrincipal implements UserDetails {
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

    public AccountPrincipal(UUID userId, UUID workspaceId, String displayName, String workspaceName, String email,
            String passwordHash, WorkspaceRole role) {
        this(userId, workspaceId, displayName, workspaceName, email, passwordHash, role, true, false,
                UUID.randomUUID());
    }

    public AccountPrincipal(UUID userId, UUID workspaceId, String displayName, String workspaceName, String email,
            String passwordHash, WorkspaceRole role, boolean emailVerified, boolean mfaEnabled, UUID securityStamp) {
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
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override public String getPassword() { return passwordHash; }
    @Override public String getUsername() { return email; }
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
