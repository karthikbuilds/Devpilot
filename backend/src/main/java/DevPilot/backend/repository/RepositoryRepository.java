package DevPilot.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.Repository;

public interface RepositoryRepository extends JpaRepository<Repository, UUID> {
    List<Repository> findByUserIdOrderByFullNameAsc(UUID userId);

    Optional<Repository> findByIdAndUserId(UUID id, UUID userId);

    Optional<Repository> findByUserIdAndGithubRepoId(UUID userId, Long githubRepoId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Repository r
            set r.indexStatus = :indexing,
                r.filesProcessed = 0,
                r.filesTotal = 0,
                r.chunkCount = 0,
                r.errorMessage = null,
                r.updatedAt = :updatedAt
            where r.id = :repoId
                and r.userId = :userId
                and (r.indexStatus <> :indexing or r.updatedAt < :staleBefore)
            """)
    int claimForIndexing(
            @Param("repoId") UUID repoId,
            @Param("userId") UUID userId,
            @Param("indexing") IndexStatus indexing,
            @Param("updatedAt") Instant updatedAt,
            @Param("staleBefore") Instant staleBefore);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("""
            update Repository r
            set r.indexStatus = :pending,
                r.filesProcessed = 0,
                r.filesTotal = 0,
                r.chunkCount = 0,
                r.errorMessage = :error,
                r.updatedAt = :updatedAt
            where r.indexStatus = :indexing
                and r.updatedAt < :staleBefore
            """)
    int resetInterruptedIndexing(
            @Param("indexing") IndexStatus indexing,
            @Param("pending") IndexStatus pending,
            @Param("error") String error,
            @Param("updatedAt") Instant updatedAt,
            @Param("staleBefore") Instant staleBefore);
}