package com.portfolio.generator.repository;

import com.portfolio.generator.model.Portfolio;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PortfolioRepository extends JpaRepository<Portfolio, Long> {
    Optional<Portfolio> findBySlugIgnoreCase(String slug);
    Optional<Portfolio> findByUserGithubUsernameIgnoreCase(String githubUsername);
    boolean existsBySlugIgnoreCaseAndIdNot(String slug, Long id);
    boolean existsBySlugIgnoreCase(String slug);
    List<Portfolio> findAllByOrderByUpdatedAtDesc();
}
