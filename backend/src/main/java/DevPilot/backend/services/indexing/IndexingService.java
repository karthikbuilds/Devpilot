package DevPilot.backend.services.indexing;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;

import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.Repository;
import DevPilot.backend.exceptions.BadRequestException;
import DevPilot.backend.exceptions.NotFoundException;
import DevPilot.backend.entity.RepositoryIndexedFile;
import DevPilot.backend.repository.RepositoryRepository;
import DevPilot.backend.repository.RepositoryIndexedFileRepository;
import DevPilot.backend.services.UserService;
import DevPilot.backend.services.ai.RagSettings;
import DevPilot.backend.services.github.GitHubRateLimiter;
import DevPilot.backend.services.github.GithubApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class IndexingService {
    private static final int VECTOR_BATCH_SIZE = 32;
    private static final int PROGRESS_EVERY_N_FILES = 5;
    private static final Duration INDEXING_STALE_AFTER = Duration.ofMinutes(5);

    private final RepositoryRepository repositoryRepository;
    private final RepositoryIndexedFileRepository indexedFileRepository;
    private final UserService userService;
    private final GithubApiClient gitHubApiClient;
    private final CodeFileFilter fileFilter;
    private final CodeChunker codeChunker;
    private final GitHubRateLimiter rateLimiter;
    private final EmbeddingRateLimiter embeddingRateLimiter;
    private final VectorStore vectorStore;

    @Value("${app.indexing.max-file-bytes:102400}")
    private long maxFileBytes;

    @Value("${app.indexing.recovery-enabled:true}")
    private boolean startupRecoveryEnabled = true;

    public Repository startIndexing(UUID repoId, UUID userId) {
        Repository repo = repositoryRepository.findByIdAndUserId(repoId, userId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));

        Instant now = Instant.now();
        int claimed = repositoryRepository.claimForIndexing(
                repoId, userId, IndexStatus.INDEXING, now, now.minus(INDEXING_STALE_AFTER));
        if (claimed == 0) {
            throw new BadRequestException("Repository is already being indexed");
        }

        repo.setIndexStatus(IndexStatus.INDEXING);
        repo.setFilesProcessed(0);
        repo.setFilesTotal(0);
        repo.setChunkCount(0);
        repo.setErrorMessage(null);
        repo.setUpdatedAt(now);
        return repo;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedIndexing() {
        if (!startupRecoveryEnabled) {
            return;
        }

        Instant now = Instant.now();
        int recovered = repositoryRepository.resetInterruptedIndexing(
                IndexStatus.INDEXING,
                IndexStatus.PENDING,
                "Indexing stopped making progress and was marked pending. Please retry indexing.",
                now,
                now.minus(INDEXING_STALE_AFTER));
        if (recovered > 0) {
            log.warn("Reset {} interrupted repository indexing job(s)", recovered);
        }
    }

    @Async("indexingExecutor")
    public void indexAsync(UUID repoId, UUID userId) {
        try {
            doIndex(repoId, userId);
        } catch (Exception ex) {
            log.error("Indexing failed for repo {}", repoId, ex);
            markFailed(repoId, ex.getMessage());
        }
    }


    void doIndex(UUID repoId, UUID userId) {
        Repository repo = repositoryRepository.findByIdAndUserId(repoId, userId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
        Instant indexedPushedAt = repo.getGithubPushedAt();
        String token = userService.decryptAccessToken(userService.requiredById(userId));
        GithubApiClient.AuthenticatedClient github = gitHubApiClient.authenticatedClient(token);

        Map<String, Object> tree = github.getRepoTree(
                repo.getOwner(), repo.getName(), repo.getDefaultBranch());
        List<IndexableFile> files = listIndexableFiles(tree);
        List<RepositoryIndexedFile> indexedFiles = indexedFileRepository.findByRepositoryId(repoId);
        Map<String, RepositoryIndexedFile> indexedByPath = indexedFiles.stream()
                .collect(Collectors.toMap(RepositoryIndexedFile::getFilePath, file -> file));
        Map<String, IndexableFile> currentByPath = files.stream()
                .collect(Collectors.toMap(IndexableFile::path, file -> file));
        Set<String> currentPaths = currentByPath.keySet();
        List<RepositoryIndexedFile> removedFiles = indexedFiles.stream()
                .filter(file -> !currentPaths.contains(file.getFilePath()))
                .toList();

        if (indexedFiles.isEmpty()) {
            deleteExistingVectors(repoId.toString());
        } else {
            for (RepositoryIndexedFile removedFile : removedFiles) {
                deleteFileVectors(repoId.toString(), removedFile.getFilePath());
            }
            if (!removedFiles.isEmpty()) {
                indexedFileRepository.deleteAll(removedFiles);
            }
        }

        int totalChunks = indexedFiles.stream()
                .filter(indexedFile -> {
                    IndexableFile currentFile = currentByPath.get(indexedFile.getFilePath());
                    return currentFile != null && currentFile.blobSha().equals(indexedFile.getBlobSha());
                })
                .mapToInt(RepositoryIndexedFile::getChunkCount)
                .sum();

        updateProgress(repoId, files.size(), 0, totalChunks, IndexStatus.INDEXING, null);

        List<Document> batch = new ArrayList<>();
        Map<String, Integer> batchChunkCounts = new HashMap<>();
        Map<String, PendingIndexedFile> pendingFiles = new HashMap<>();
        int processed = 0;
        int failedFiles = 0;
        String firstFailedPath = null;
        String firstFailureReason = null;

        for (IndexableFile file : files) {
            RepositoryIndexedFile existingFile = indexedByPath.get(file.path());
            if (existingFile != null && existingFile.getBlobSha().equals(file.blobSha())) {
                processed++;
                if (processed % PROGRESS_EVERY_N_FILES == 0 || processed == files.size()) {
                    updateProgress(repoId, files.size(), processed, totalChunks, IndexStatus.INDEXING, null);
                }
                continue;
            }

            if (!indexedFiles.isEmpty()) {
                deleteFileVectors(repoId.toString(), file.path());
            }
            rateLimiter.pause();

            List<Document> chunks;
            try {
                String content = github.getFileContent(
                        repo.getOwner(), repo.getName(), file.path());
                chunks = codeChunker.chunkFile(repoId.toString(), file.path(), content);
            } catch (Exception ex) {
                log.warn("Skipping file {} in {}: {}", file.path(), repo.getFullName(), ex.getMessage());
                failedFiles++;
                if (firstFailedPath == null) {
                    firstFailedPath = file.path();
                    firstFailureReason = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                }
                processed++;
                if (processed % PROGRESS_EVERY_N_FILES == 0 || processed == files.size()) {
                    updateProgress(repoId, files.size(), processed, totalChunks, IndexStatus.INDEXING, null);
                }
                continue;
            }

            totalChunks += chunks.size();
            RepositoryIndexedFile updatedFile = existingFile != null
                    ? existingFile
                    : RepositoryIndexedFile.builder()
                            .repositoryId(repoId)
                            .filePath(file.path())
                            .build();
            updatedFile.setBlobSha(file.blobSha());
            updatedFile.setChunkCount(chunks.size());

            if (chunks.isEmpty()) {
                indexedFileRepository.save(updatedFile);
            } else {
                pendingFiles.put(file.path(), new PendingIndexedFile(updatedFile, chunks.size()));
                for (Document chunk : chunks) {
                    batch.add(chunk);
                    batchChunkCounts.merge(file.path(), 1, Integer::sum);
                    if (batch.size() == VECTOR_BATCH_SIZE) {
                        flushEmbeddingBatch(batch, batchChunkCounts, pendingFiles);
                    }
                }
            }

            processed++;
            if (processed % PROGRESS_EVERY_N_FILES == 0 || processed == files.size()) {
                updateProgress(repoId, files.size(), processed, totalChunks, IndexStatus.INDEXING, null);
            }
        }

        if (!batch.isEmpty()) {
            flushEmbeddingBatch(batch, batchChunkCounts, pendingFiles);
        }

        updateProgress(repoId, files.size(), processed, totalChunks, IndexStatus.INDEXING, null);
        if (failedFiles > 0) {
            throw new IllegalStateException(
                    "Could not index " + failedFiles + " file(s); first failure: "
                            + firstFailedPath + " (" + firstFailureReason + ")");
        }

        markReady(repoId, files.size(), processed, totalChunks, indexedPushedAt, repo.getFullName());
    }

    private void addEmbeddingBatch(List<Document> batch) {
        embeddingRateLimiter.execute(() -> vectorStore.add(batch));
    }

    private void flushEmbeddingBatch(
            List<Document> batch,
            Map<String, Integer> batchChunkCounts,
            Map<String, PendingIndexedFile> pendingFiles) {
        addEmbeddingBatch(List.copyOf(batch));

        List<RepositoryIndexedFile> completedFiles = new ArrayList<>();
        for (Map.Entry<String, Integer> batchEntry : batchChunkCounts.entrySet()) {
            PendingIndexedFile pendingFile = pendingFiles.get(batchEntry.getKey());
            pendingFile.persistedChunks += batchEntry.getValue();
            if (pendingFile.persistedChunks == pendingFile.expectedChunks) {
                completedFiles.add(pendingFile.indexedFile);
                pendingFiles.remove(batchEntry.getKey());
            }
        }
        if (!completedFiles.isEmpty()) {
            indexedFileRepository.saveAll(completedFiles);
        }

        batch.clear();
        batchChunkCounts.clear();
    }


    @SuppressWarnings("unchecked")
    private List<IndexableFile> listIndexableFiles(Map<String, Object> tree) {
        if (tree == null || !(tree.get("tree") instanceof List<?>)) {
            throw new IllegalStateException("GitHub did not return a repository file tree");
        }
        if (Boolean.TRUE.equals(tree.get("truncated"))) {
            throw new IllegalStateException("GitHub returned a truncated repository file tree");
        }

        List<Map<String, Object>> entries = (List<Map<String, Object>>) tree.get("tree");
        return entries.stream()
                .filter(entry -> "blob".equals(String.valueOf(entry.get("type"))))
                .filter(entry -> {
                    String path = String.valueOf(entry.get("path"));
                    long size = entry.get("size") instanceof Number n ? n.longValue() : 0L;
                    return fileFilter.isEligible(path, size, maxFileBytes);
                })
                .map(entry -> {
                    String path = String.valueOf(entry.get("path"));
                    String blobSha = String.valueOf(entry.get("sha"));
                    if (blobSha.isBlank() || "null".equals(blobSha)) {
                        throw new IllegalStateException("GitHub file tree omitted blob SHA for " + path);
                    }
                    return new IndexableFile(path, blobSha);
                })
                .toList();
    }

    private void deleteFileVectors(String repoId, String filePath) {
        var builder = new FilterExpressionBuilder();
        var filter = builder.and(
                builder.eq(RagSettings.METADATA_REPO_ID, repoId),
                builder.eq("filePath", filePath)).build();
        vectorStore.delete(filter);
    }

    private void deleteExistingVectors(String repoId) {
        var filter = new FilterExpressionBuilder().eq(RagSettings.METADATA_REPO_ID, repoId).build();
        vectorStore.delete(filter);
    }

    private record IndexableFile(String path, String blobSha) {
    }

    private static final class PendingIndexedFile {
        private final RepositoryIndexedFile indexedFile;
        private final int expectedChunks;
        private int persistedChunks;

        private PendingIndexedFile(RepositoryIndexedFile indexedFile, int expectedChunks) {
            this.indexedFile = indexedFile;
            this.expectedChunks = expectedChunks;
        }
    }

    protected void updateProgress(
            UUID repoId,
            int total,
            int processed,
            int chunks,
            IndexStatus status,
            String error) {
        repositoryRepository.findById(repoId).ifPresent(repo -> {
            repo.setFilesTotal(total);
            repo.setFilesProcessed(processed);
            repo.setChunkCount(chunks);
            repo.setIndexStatus(status);
            repo.setErrorMessage(error);
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
        });
    }

    protected void markReady(
            UUID repoId,
            int totalFiles,
            int processedFiles,
            int totalChunks,
            Instant indexedPushedAt,
            String fullName) {
        repositoryRepository.findById(repoId).ifPresent(repo -> {
            repo.setIndexStatus(java.util.Objects.equals(repo.getGithubPushedAt(), indexedPushedAt)
                    ? IndexStatus.READY
                    : IndexStatus.PENDING);
            repo.setFilesTotal(totalFiles);
            repo.setFilesProcessed(processedFiles);
            repo.setChunkCount(totalChunks);
            repo.setIndexedAt(Instant.now());
            repo.setIndexedPushedAt(indexedPushedAt);
            repo.setErrorMessage(null);
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
        });
        log.info("Indexed {} files ({} chunks) for {}", processedFiles, totalChunks, fullName);
    }

    protected void markFailed(UUID repoId, String message) {
        repositoryRepository.findById(repoId).ifPresent(repo -> {
            repo.setIndexStatus(IndexStatus.FAILED);
            repo.setErrorMessage(message != null && message.length() > 2000
                    ? message.substring(0, 2000)
                    : message);
            repo.setUpdatedAt(Instant.now());
            repositoryRepository.save(repo);
        });
    }

}