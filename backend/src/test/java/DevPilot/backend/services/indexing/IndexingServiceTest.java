package DevPilot.backend.services.indexing;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.RepositoryIndexedFile;
import DevPilot.backend.entity.User;
import DevPilot.backend.repository.RepositoryIndexedFileRepository;
import DevPilot.backend.repository.RepositoryRepository;
import DevPilot.backend.services.UserService;
import DevPilot.backend.services.github.GitHubRateLimiter;
import DevPilot.backend.services.github.GithubApiClient;
import DevPilot.backend.entity.Repository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IndexingServiceTest {
    private final UUID repoId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final Instant pushedAt = Instant.parse("2026-12-30T00:00:00Z");

    private final RepositoryRepository repositoryRepository = mock(RepositoryRepository.class);
    private final RepositoryIndexedFileRepository indexedFileRepository =
            mock(RepositoryIndexedFileRepository.class);
    private final UserService userService = mock(UserService.class);
    private final GithubApiClient githubApiClient = mock(GithubApiClient.class);
    private final GithubApiClient.AuthenticatedClient github =
            mock(GithubApiClient.AuthenticatedClient.class);
    private final CodeChunker codeChunker = mock(CodeChunker.class);
    private final GitHubRateLimiter githubRateLimiter = mock(GitHubRateLimiter.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final EmbeddingRateLimiter embeddingRateLimiter = new EmbeddingRateLimiter(1_200);
    private final Repository repository = Repository.builder()
            .id(repoId)
            .userId(userId)
            .owner("owner")
            .name("repo")
            .fullName("owner/repo")
            .defaultBranch("main")
            .githubPushedAt(pushedAt)
            .indexedPushedAt(pushedAt)
            .indexStatus(IndexStatus.INDEXING)
            .build();
    private final User user = mock(User.class);
    private RepositoryIndexedFile deletedRecord;
    private IndexingService indexingService;

    @BeforeEach
    void setUp() {
        indexingService = new IndexingService(
                repositoryRepository,
                indexedFileRepository,
                userService,
                githubApiClient,
                new CodeFileFilter(),
                codeChunker,
                githubRateLimiter,
                embeddingRateLimiter,
                vectorStore);
        ReflectionTestUtils.setField(indexingService, "maxFileBytes", 102_400L);

        when(repositoryRepository.findByIdAndUserId(repoId, userId)).thenReturn(Optional.of(repository));
        when(repositoryRepository.findById(repoId)).thenReturn(Optional.of(repository));
        when(userService.requiredById(userId)).thenReturn(user);
        when(userService.decryptAccessToken(user)).thenReturn("access-token");
        when(githubApiClient.authenticatedClient("access-token")).thenReturn(github);
        when(github.getRepoTree("owner", "repo", "main")).thenReturn(Map.of(
                "tree", List.of(
                        treeEntry("src/unchanged.java", "same-sha"),
                        treeEntry("src/changed.java", "new-sha"),
                        treeEntry("src/new.java", "new-file-sha")),
                "truncated", false));
        deletedRecord = indexedFile("src/deleted.java", "deleted-sha", 1);
        when(indexedFileRepository.findByRepositoryId(repoId)).thenReturn(List.of(
                indexedFile("src/unchanged.java", "same-sha", 2),
                indexedFile("src/changed.java", "old-sha", 3),
                deletedRecord));
        when(github.getFileContent("owner", "repo", "src/changed.java")).thenReturn("changed content");
        when(github.getFileContent("owner", "repo", "src/new.java")).thenReturn("new content");
        when(codeChunker.chunkFile(repoId.toString(), "src/changed.java", "changed content"))
                .thenReturn(List.of(new Document("changed chunk")));
        when(codeChunker.chunkFile(repoId.toString(), "src/new.java", "new content"))
                .thenReturn(List.of(new Document("new chunk")));
    }

    @Test
    void reindexesOnlyChangedAndNewFilesAndRemovesDeletedFileVectors() {
        indexingService.doIndex(repoId, userId);

        verify(github, never()).getFileContent("owner", "repo", "src/unchanged.java");
        verify(github).getFileContent("owner", "repo", "src/changed.java");
        verify(github).getFileContent("owner", "repo", "src/new.java");
        verify(vectorStore, times(3)).delete(any(Filter.Expression.class));
        verify(vectorStore).add(any(List.class));
        verify(indexedFileRepository).deleteAll(List.of(deletedRecord));
        verify(indexedFileRepository).saveAll(argThat(savedFiles -> {
            List<RepositoryIndexedFile> saved = new ArrayList<>();
            savedFiles.forEach(saved::add);
            return saved.size() == 2
                    && saved.stream().anyMatch(file -> file.getFilePath().equals("src/changed.java")
                            && file.getBlobSha().equals("new-sha")
                            && file.getChunkCount() == 1)
                    && saved.stream().anyMatch(file -> file.getFilePath().equals("src/new.java")
                            && file.getBlobSha().equals("new-file-sha")
                            && file.getChunkCount() == 1);
        }));
        assertThat(repository.getChunkCount()).isEqualTo(4);
        assertThat(repository.getFilesTotal()).isEqualTo(3);
        assertThat(repository.getFilesProcessed()).isEqualTo(3);
        assertThat(repository.getIndexStatus()).isEqualTo(IndexStatus.READY);
    }

    @Test
    void startIndexingUsesAnAtomicDatabaseClaim() {
        repository.setIndexStatus(IndexStatus.PENDING);
        when(repositoryRepository.claimForIndexing(
                eq(repoId), eq(userId), eq(IndexStatus.INDEXING),
                any(Instant.class), any(Instant.class)))
                .thenReturn(1);

        Repository started = indexingService.startIndexing(repoId, userId);

        assertThat(started.getIndexStatus()).isEqualTo(IndexStatus.INDEXING);
        verify(repositoryRepository).claimForIndexing(
                eq(repoId), eq(userId), eq(IndexStatus.INDEXING),
                any(Instant.class), any(Instant.class));
    }

    @Test
    void startIndexingCanClaimAStaleIndexingRecord() {
        repository.setIndexStatus(IndexStatus.INDEXING);
        when(repositoryRepository.claimForIndexing(
                eq(repoId), eq(userId), eq(IndexStatus.INDEXING),
                any(Instant.class), any(Instant.class)))
                .thenReturn(1);

        Repository started = indexingService.startIndexing(repoId, userId);

        assertThat(started.getIndexStatus()).isEqualTo(IndexStatus.INDEXING);
    }

    @Test
    void startIndexingRejectsWhenAnotherRequestWinsTheDatabaseClaim() {
        repository.setIndexStatus(IndexStatus.PENDING);
        when(repositoryRepository.claimForIndexing(
                eq(repoId), eq(userId), eq(IndexStatus.INDEXING),
                any(Instant.class), any(Instant.class)))
                .thenReturn(0);

        assertThatThrownBy(() -> indexingService.startIndexing(repoId, userId))
                .hasMessage("Repository is already being indexed");
    }

    @Test
    void startupRecoveryResetsInterruptedIndexingStatuses() {
        when(repositoryRepository.resetInterruptedIndexing(
                eq(IndexStatus.INDEXING), eq(IndexStatus.PENDING), anyString(),
                any(Instant.class), any(Instant.class)))
                .thenReturn(1);

        indexingService.recoverInterruptedIndexing();

        verify(repositoryRepository).resetInterruptedIndexing(
                eq(IndexStatus.INDEXING), eq(IndexStatus.PENDING), anyString(),
                any(Instant.class), any(Instant.class));
    }

    private static Map<String, Object> treeEntry(String path, String sha) {
        return Map.of("type", "blob", "path", path, "sha", sha, "size", 128);
    }

    private RepositoryIndexedFile indexedFile(String path, String sha, int chunkCount) {
        return RepositoryIndexedFile.builder()
                .repositoryId(repoId)
                .filePath(path)
                .blobSha(sha)
                .chunkCount(chunkCount)
                .build();
    }
}
