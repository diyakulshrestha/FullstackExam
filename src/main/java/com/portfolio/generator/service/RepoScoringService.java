package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.*;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Ranks public GitHub repositories using a transparent, documented scoring formula (0-100):
 * - Star impact: min(40.0, log10(stars + 1) * 14.0)
 * - Fork traction: min(15.0, log10(forks + 1) * 10.0)
 * - Recency: max(0.0, 20.0 - daysSinceLastPush * 0.05)
 * - Documentation: (hasDescription ? 5.0 : 0.0) + (hasReadme ? 10.0 : 0.0)
 * - Ecosystem: (hasLanguage ? 5.0 : 0.0) + min(5.0, topicsCount * 1.5)
 * - Penalties: -15.0 for forks (unless >= 50 stars), -20.0 for archived repos.
 */
@Service
public class RepoScoringService {

    public static final int FEATURED_LIMIT = 6;

    public ScoreBreakdown score(GitHubRepo repo, boolean hasReadme) {
        double starScore = Math.min(40.0, Math.log10(Math.max(0, repo.stargazersCount()) + 1.0) * 14.0);
        double forkScore = Math.min(15.0, Math.log10(Math.max(0, repo.forksCount()) + 1.0) * 10.0);

        double recencyScore = 5.0;
        if (repo.pushedAt() != null && !repo.pushedAt().isBlank()) {
            try {
                Instant pushed = Instant.parse(repo.pushedAt());
                long days = Math.max(0, ChronoUnit.DAYS.between(pushed, Instant.now()));
                recencyScore = Math.max(0.0, 20.0 - days * 0.05);
            } catch (Exception ignored) {
                recencyScore = 5.0;
            }
        }

        double docScore = 0.0;
        if (repo.description() != null && !repo.description().isBlank()) {
            docScore += 5.0;
        }
        if (hasReadme) {
            docScore += 10.0;
        }

        double ecoScore = 0.0;
        if (repo.language() != null && !repo.language().isBlank()) {
            ecoScore += 5.0;
        }
        int topicsCount = repo.topics() == null ? 0 : repo.topics().size();
        ecoScore += Math.min(5.0, topicsCount * 1.5);

        double penalty = 0.0;
        if (repo.fork() && repo.stargazersCount() < 50) {
            penalty += 15.0;
        }
        if (repo.archived()) {
            penalty += 20.0;
        }

        double raw = starScore + forkScore + recencyScore + docScore + ecoScore - penalty;
        double total = Math.round(Math.max(0.0, Math.min(100.0, raw)) * 100.0) / 100.0;

        return new ScoreBreakdown(
                round2(starScore),
                round2(forkScore),
                round2(recencyScore),
                round2(docScore),
                round2(ecoScore),
                round2(penalty),
                total
        );
    }

    public List<ScoredRepo> rankAndSelectFeatured(
            List<GitHubRepo> repos,
            Map<String, Map<String, Long>> repoLanguages,
            Map<String, String> readmes
    ) {
        List<ScoredRepo> scored = new ArrayList<>();
        for (GitHubRepo repo : repos) {
            String readme = readmes.getOrDefault(repo.name(), "");
            boolean hasReadme = !readme.isBlank();
            ScoreBreakdown breakdown = score(repo, hasReadme);
            Map<String, Long> langs = repoLanguages.getOrDefault(repo.name(), Map.of());
            scored.add(new ScoredRepo(repo, langs, readme, breakdown, false));
        }

        scored.sort(Comparator
                .comparingDouble((ScoredRepo s) -> s.breakdown().totalScore()).reversed()
                .thenComparing(Comparator.comparingInt((ScoredRepo s) -> s.repo().stargazersCount()).reversed())
                .thenComparing(s -> s.repo().name(), String.CASE_INSENSITIVE_ORDER));

        List<ScoredRepo> result = new ArrayList<>(scored.size());
        for (int i = 0; i < scored.size(); i++) {
            ScoredRepo s = scored.get(i);
            boolean isFeatured = i < FEATURED_LIMIT;
            result.add(new ScoredRepo(s.repo(), s.languages(), s.readmeExcerpt(), s.breakdown(), isFeatured));
        }
        return result;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
