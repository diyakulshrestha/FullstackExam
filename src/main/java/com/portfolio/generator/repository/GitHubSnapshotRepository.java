package com.portfolio.generator.repository;

import com.portfolio.generator.model.GitHubSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface GitHubSnapshotRepository extends JpaRepository<GitHubSnapshot, Long> {
    Optional<GitHubSnapshot> findTopByUsernameIgnoreCaseOrderByFetchedAtDesc(String username);
}
