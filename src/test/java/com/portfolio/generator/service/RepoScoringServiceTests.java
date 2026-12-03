package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.GitHubRepo;
import com.portfolio.generator.dto.GitHubData.ScoreBreakdown;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepoScoringServiceTests {

    private final RepoScoringService service = new RepoScoringService();

    @Test
    void calculatesDocumentedRepositoryScore() {
        GitHubRepo repo = new GitHubRepo(
                1, "portfolio", "member/portfolio", "A portfolio project",
                "https://example.com", null, "Java", List.of("spring", "github"),
                100, 20, false, false,
                "2026-12-01T00:00:00Z", "2026-12-01T00:00:00Z", 100
        );

        ScoreBreakdown breakdown = service.score(repo, true, Instant.parse("2026-12-03T00:00:00Z"));

        assertTrue(breakdown.starScore() > 0);
        assertEquals(15.0, breakdown.documentationScore());
        assertEquals(8.0, breakdown.ecosystemScore());
        assertTrue(breakdown.totalScore() <= 100);
    }

    @Test
    void appliesForkAndArchivePenalties() {
        GitHubRepo repo = new GitHubRepo(
                2, "old-fork", "member/old-fork", null,
                "https://example.com", null, null, List.of(),
                10, 2, true, true,
                null, null, 100
        );

        ScoreBreakdown breakdown = service.score(repo, false, Instant.parse("2026-12-03T00:00:00Z"));

        assertEquals(-35.0, breakdown.penalty());
        assertEquals(0.0, breakdown.totalScore());
    }
}
