package DevPilot.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.User;
import DevPilot.backend.repository.RepositoryRepository;
import DevPilot.backend.services.github.GithubApiClient;
import devPilot.backend.entity.Repository;

@ExtendWith(MockitoExtension.class)
class RepoServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final Instant PREVIOUS_PUSH = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant LATEST_PUSH = Instant.parse("2026-01-02T00:00:00Z");

    @Mock
    private RepositoryRepository repositoryRepository;
    @Mock
    private UserService userService;
    @Mock
    private GithubApiClient gitHubApiClient;

    private RepoService repoService;
    private Repository repository;

    @BeforeEach
    void setUp() {
        repoService = new RepoService(repositoryRepository, userService, gitHubApiClient);

        User user = new User();
        user.setId(USER_ID);
        when(userService.requiredById(USER_ID)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("token");

        repository = Repository.builder()
                .id(UUID.randomUUID())
                .userId(USER_ID)
                .githubRepoId(42L)
                .owner("octocat")
                .name("hello-world")
                .fullName("octocat/hello-world")
                .defaultBranch("main")
                .indexStatus(IndexStatus.READY)
                .indexedAt(PREVIOUS_PUSH)
                .indexedPushedAt(PREVIOUS_PUSH)
                .build();

        when(repositoryRepository.findByUserIdOrderByFullNameAsc(USER_ID))
                .thenReturn(List.of(repository));
        when(repositoryRepository.saveAll(any())).thenReturn(List.of(repository));
    }

    @Test
    void marksIndexedRepositoryOutdatedAfterNewGitHubPush() {
        when(gitHubApiClient.listUserRepos("token")).thenReturn(List.of(remoteRepo(LATEST_PUSH)));

        var result = repoService.syncAndListRepos(USER_ID);

        assertThat(repository.getGithubPushedAt()).isEqualTo(LATEST_PUSH);
        assertThat(result.getFirst().indexStatus()).isEqualTo(IndexStatus.OUTDATED);
    }

    @Test
    void leavesRepositoryReadyWhenGitHubPushMatchesIndexedSnapshot() {
        when(gitHubApiClient.listUserRepos("token")).thenReturn(List.of(remoteRepo(PREVIOUS_PUSH)));

        var result = repoService.syncAndListRepos(USER_ID);

        assertThat(result.getFirst().indexStatus()).isEqualTo(IndexStatus.READY);
    }

    private static Map<String, Object> remoteRepo(Instant pushedAt) {
        return Map.of(
                "id", 42L,
                "full_name", "octocat/hello-world",
                "private", false,
                "default_branch", "main",
                "pushed_at", pushedAt.toString());
    }
}
