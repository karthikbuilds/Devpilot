package DevPilot.backend.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import DevPilot.backend.entity.RepositoryIndexedFile;

public interface RepositoryIndexedFileRepository extends JpaRepository<RepositoryIndexedFile, UUID> {
    List<RepositoryIndexedFile> findByRepositoryId(UUID repositoryId);
}
