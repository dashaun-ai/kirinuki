package ai.dashaun.kirinuki;

import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import ai.dashaun.kirinuki.account.AccountPrincipal;
import ai.dashaun.kirinuki.account.AccountRegistration;
import ai.dashaun.kirinuki.account.AccountService;
import ai.dashaun.kirinuki.account.AccountUserDetailsService;
import ai.dashaun.kirinuki.account.AccountTokenRepository;
import ai.dashaun.kirinuki.account.AppUserRepository;
import ai.dashaun.kirinuki.account.AuthThrottleRepository;
import ai.dashaun.kirinuki.account.MfaRecoveryCodeRepository;
import ai.dashaun.kirinuki.account.SignupForm;
import ai.dashaun.kirinuki.account.WorkspaceInvitationRepository;
import ai.dashaun.kirinuki.account.Workspace;
import ai.dashaun.kirinuki.account.WorkspaceMembershipRepository;
import ai.dashaun.kirinuki.account.WorkspaceRepository;
import ai.dashaun.kirinuki.edit.DesignedEditRepository;
import ai.dashaun.kirinuki.editor.ClipProjectRepository;
import ai.dashaun.kirinuki.editor.ProjectRevisionRepository;
import ai.dashaun.kirinuki.publish.PublishJobRepository;
import ai.dashaun.kirinuki.publish.SocialConnectionRepository;
import ai.dashaun.kirinuki.review.ClipReviewRepository;
import ai.dashaun.kirinuki.video.VideoRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    public static final String TEST_EMAIL = "owner@example.com";
    public static final String TEST_PASSWORD = "correct-horse-42";

    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));

    static {
        postgres.start();
    }

    @Autowired
    protected RestTestClient client;

    @Autowired
    protected VideoRepository videoRepository;

    @Autowired
    protected ClipReviewRepository clipReviewRepository;

    @Autowired
    protected DesignedEditRepository designedEditRepository;

    @Autowired
    protected ClipProjectRepository clipProjectRepository;

    @Autowired
    protected ProjectRevisionRepository projectRevisionRepository;

    @Autowired
    private AppUserRepository userRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private AccountUserDetailsService userDetailsService;

    @Autowired private AccountTokenRepository accountTokenRepository;
    @Autowired private WorkspaceInvitationRepository invitationRepository;
    @Autowired private MfaRecoveryCodeRepository recoveryCodeRepository;
    @Autowired private AuthThrottleRepository authThrottleRepository;
    @Autowired private PublishJobRepository publishJobRepository;
    @Autowired private SocialConnectionRepository socialConnectionRepository;

    @BeforeEach
    void clearDatabase() {
        publishJobRepository.deleteAll();
        socialConnectionRepository.deleteAll();
        projectRevisionRepository.deleteAll();
        clipProjectRepository.deleteAll();
        clipReviewRepository.deleteAll();
        designedEditRepository.deleteAll();
        videoRepository.deleteAll();
        recoveryCodeRepository.deleteAll();
        invitationRepository.deleteAll();
        accountTokenRepository.deleteAll();
        authThrottleRepository.deleteAll();
        membershipRepository.deleteAll();
        userRepository.deleteAll();
        workspaceRepository.deleteAll();
        workspaceRepository.save(new Workspace(Workspace.LEGACY_WORKSPACE_ID, "Kirinuki workspace", Instant.now()));
        registerAccount(TEST_EMAIL, TEST_PASSWORD, "Test workspace");
        client = clientFor(TEST_EMAIL, TEST_PASSWORD);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    protected final AccountRegistration registerAccount(String email, String password, String workspaceName) {
        SignupForm form = new SignupForm();
        form.setDisplayName("Test Owner");
        form.setEmail(email);
        form.setPassword(password);
        form.setConfirmPassword(password);
        form.setWorkspaceName(workspaceName);
        return accountService.signup(form);
    }

    protected final RestTestClient clientFor(String email, String password) {
        return client.mutate()
                .defaultHeaders(headers -> headers.setBasicAuth(email, password))
                .build();
    }

    protected final void authenticateTestWorkspace() {
        AccountPrincipal principal = (AccountPrincipal) userDetailsService.loadUserByUsername(TEST_EMAIL);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }
}
