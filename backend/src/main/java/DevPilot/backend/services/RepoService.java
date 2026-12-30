package DevPilot.backend.services;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import DevPilot.backend.dto.IndexStatusResponse;
import DevPilot.backend.dto.RepositoryResponse;
import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.User;
import DevPilot.backend.exceptions.NotFoundException;
import DevPilot.backend.repository.RepositoryRepository;
import DevPilot.backend.services.github.GithubApiClient;
import devPilot.backend.entity.Repository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RepoService {
    private final RepositoryRepository repositoryRepository;
    private final UserService userService;
    private final GithubApiClient gitHubApiClient;

    public List<RepositoryResponse> syncAndListRepos(UUID userId) {
        User user = userService.requiredById(userId);
        String token = userService.decryptAccessToken(user);
        List<Map<String, Object>> remoteRepos = gitHubApiClient.listUserRepos(token);

        Map<Long, Repository> existingByGithubId = repositoryRepository
                .findByUserIdOrderByFullNameAsc(userId)
                .stream()
                .collect(Collectors.toMap(Repository::getGithubRepoId, Function.identity()));
        List<Repository> repositories = new ArrayList<>(remoteRepos.size());

        for (Map<String, Object> remote : remoteRepos) {
            Long githubRepoId = toLong(remote.get("id"));
            Repository repo = existingByGithubId.computeIfAbsent(githubRepoId, ignored -> new Repository());

            String fullName = String.valueOf(remote.get("full_name"));
            String[] parts = fullName.split("/", 2);

            repo.setUserId(userId);
            repo.setGithubRepoId(githubRepoId);
            repo.setOwner(parts.length > 0 ? parts[0] : String.valueOf(remote.get("owner")));
            repo.setName(parts.length > 1 ? parts[1] : String.valueOf(remote.get("name")));
            repo.setFullName(fullName);
            repo.setPrivate(Boolean.TRUE.equals(remote.get("private")));
            repo.setDefaultBranch(remote.get("default_branch") != null
                    ? String.valueOf(remote.get("default_branch"))
                    : "main");
            repo.setLanguage(remote.get("language") != null ? String.valueOf(remote.get("language")) : null);
            repo.setHtmlUrl(remote.get("html_url") != null ? String.valueOf(remote.get("html_url")) : null);
            repo.setDescription(remote.get("description") != null ? String.valueOf(remote.get("description")) : null);
            Instant githubPushedAt = toInstant(remote.get("pushed_at"));
            repo.setGithubPushedAt(githubPushedAt);
            updateIndexStatus(repo, githubPushedAt);
            repo.setUpdatedAt(Instant.now());
            if (repo.getOwner() == null || repo.getOwner().isBlank()) {
                Object ownerObj = remote.get("owner");
                if (ownerObj instanceof Map<?, ?> ownerMap && ownerMap.get("login") != null) {
                    repo.setOwner(String.valueOf(ownerMap.get("login")));
                }
            }
            repositories.add(repo);
        }

        return repositoryRepository.saveAll(repositories).stream()
                .sorted((a, b) -> a.getFullName().compareToIgnoreCase(b.getFullName()))
                .map(this::toResponse)
                .toList();
    }


    @Transactional(readOnly = true)
    public List<RepositoryResponse> listStored(UUID userId) {
        return repositoryRepository.findByUserIdOrderByFullNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Repository requireOwned(UUID repoId, UUID userId) {
        return repositoryRepository.findByIdAndUserId(repoId, userId)
                .orElseThrow(() -> new NotFoundException("Repository not found"));
    }


    @Transactional(readOnly = true)
    public IndexStatusResponse status(UUID repoId, UUID userId) {
        Repository repo = requireOwned(repoId, userId);
        return new IndexStatusResponse(
                repo.getId(),
                repo.getIndexStatus(),
                repo.getFilesTotal(),
                repo.getFilesProcessed(),
                repo.getChunkCount(),
                repo.getIndexedAt(),
                repo.getErrorMessage());
    }

    public RepositoryResponse toResponse(Repository repo) {
        return new RepositoryResponse(
                repo.getId(),
                repo.getGithubRepoId(),
                repo.getOwner(),
                repo.getName(),
                repo.getFullName(),
                repo.isPrivate(),
                repo.getDefaultBranch(),
                repo.getLanguage(),
                repo.getHtmlUrl(),
                repo.getDescription(),
                repo.getIndexStatus(),
                repo.getIndexedAt(),
                repo.getChunkCount(),
                repo.getFilesTotal(),
                repo.getFilesProcessed(),
                repo.getErrorMessage());
    }

    private static Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(String.valueOf(value));
    }

    private static Instant toInstant(Object value) {
        return value == null ? null : Instant.parse(String.valueOf(value));
    }

    private static void updateIndexStatus(Repository repo, Instant githubPushedAt) {
        if (repo.getIndexedAt() == null
                || githubPushedAt == null
                || repo.getIndexStatus() == IndexStatus.INDEXING
                || repo.getIndexStatus() == IndexStatus.FAILED) {
            return;
        }

        if (!githubPushedAt.equals(repo.getIndexedPushedAt())) {
            repo.setIndexStatus(IndexStatus.OUTDATED);
        } else if (repo.getIndexStatus() == IndexStatus.OUTDATED) {
            repo.setIndexStatus(IndexStatus.READY);
        }
    }
}