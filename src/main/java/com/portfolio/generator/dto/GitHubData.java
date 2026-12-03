package com.portfolio.generator.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public class GitHubData {

    public record GitHubProfile(
            String login,
            String name,
            String email,
            String avatarUrl,
            String bio,
            String location,
            String company,
            String blog,
            int followers,
            int following,
            int publicRepos
    ) {}

    public record GitHubRepo(
            long id,
            String name,
            String fullName,
            String description,
            String htmlUrl,
            String homepage,
            String language,
            List<String> topics,
            int stargazersCount,
            int forksCount,
            boolean fork,
            boolean archived,
            String pushedAt,
            String updatedAt,
            int sizeKb
    ) {}

    public record ScoreBreakdown(
            double starScore,
            double forkScore,
            double recencyScore,
            double documentationScore,
            double ecosystemScore,
            double penalty,
            double totalScore
    ) {}

    public record ScoredRepo(
            GitHubRepo repo,
            Map<String, Long> languages,
            String readmeExcerpt,
            ScoreBreakdown breakdown,
            boolean featured
    ) {}

    public record GitHubSnapshotBundle(
            Long snapshotId,
            String username,
            GitHubProfile profile,
            List<GitHubRepo> repos,
            Map<String, Map<String, Long>> repoLanguages,
            Map<String, Long> aggregatedLanguages,
            Map<String, String> readmes,
            String source,
            Instant fetchedAt,
            boolean cacheHit
    ) {}
}
