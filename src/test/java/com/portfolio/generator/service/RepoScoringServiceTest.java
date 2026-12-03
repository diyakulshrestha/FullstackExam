package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.GitHubRepo;
import com.portfolio.generator.dto.GitHubData.ScoredRepo;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RepoScoringServiceTest {

    private final RepoScoringService scoringService = new RepoScoringService();

    @Test
    void ranksTopSixFeaturedAndAppliesPenalties() {
        String recent = Instant.now().toString();
        List<GitHubRepo> repos = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            repos.add(new GitHubRepo(
                    i,
                    "repo-" + i,
                    "user/repo-" + i,
                    "Description " + i,
                    "https://github.com/user/repo-" + i,
                    "",
                    "Java",
                    List.of("spring", "api"),
                    i * 25,
                    i * 4,
                    false,
                    false,
                    recent,
                    recent,
                    1000
            ));
        }
        // Add a fork with low stars
        repos.add(new GitHubRepo(
                99, "forked-repo", "user/forked-repo", "Fork",
                "https://github.com/user/forked-repo", "", "Python",
                List.of(), 1, 0, true, false, recent, recent, 100
        ));

        List<ScoredRepo> ranked = scoringService.rankAndSelectFeatured(
                repos,
                Map.of(),
                Map.of("repo-8", "# Repo 8\nDetailed README")
        );

        assertThat(ranked).hasSize(9);
        assertThat(ranked.stream().filter(ScoredRepo::featured).count()).isEqualTo(6);
        assertThat(ranked.get(0).repo().name()).isEqualTo("repo-8");
        assertThat(ranked.get(0).breakdown().documentationScore()).isEqualTo(15.0);
        assertThat(ranked.get(8).repo().name()).isEqualTo("forked-repo");
        assertThat(ranked.get(8).breakdown().penalty()).isEqualTo(15.0);
    }
}
