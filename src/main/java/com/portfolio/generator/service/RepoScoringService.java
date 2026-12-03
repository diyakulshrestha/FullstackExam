package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.GitHubRepo;
import com.portfolio.generator.dto.GitHubData.ScoreBreakdown;
import com.portfolio.generator.dto.GitHubData.ScoredRepo;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
public class RepoScoringService {

    public ScoreBreakdown score(GitHubRepo repo, boolean readmePresent, Instant now) {
        double starScore = Math.min(40.0, Math.log10(repo.stargazersCount() + 1.0) * 14.0);
        double forkScore = Math.min(15.0, Math.log10(repo.forksCount() + 1.0) * 10.0);

        long daysSincePush = daysSincePush(repo, now);
        double recencyScore = Math.max(0.0, 20.0 - daysSincePush * 0.05);

        double documentationScore = (repo.description() == null || repo.description().isBlank() ? 0.0 : 5.0);
        if (readmePresent) {
            documentationScore += 10.0;
        }

        double ecosystemScore = repo.language() == null || repo.language().isBlank()
                ? 0.0
                : 5.0;
        ecosystemScore += Math.min(5.0, repo.topics().size() * 1.5);

        double penalty = 0.0;
        if (repo.fork() && repo.stargazersCount() < 50) {
            penalty -= 15.0;
        }
        if (repo.archived()) {
            penalty -= 20.0;
        }

        double total = Math.max(0.0, Math.min(100.0,
                starScore + forkScore + recencyScore + documentationScore + ecosystemScore + penalty));

        return new ScoreBreakdown(
                starScore,
                forkScore,
                recencyScore,
                documentationScore,
                ecosystemScore,
                penalty,
                total
        );
    }

    public List<ScoredRepo> rank(List<ScoredRepo> repos, Instant now) {
        List<ScoredRepo> ranked = new ArrayList<>(repos.stream()
                .map(scored -> new ScoredRepo(
                        scored.repo(),
                        scored.languages(),
                        scored.readmeExcerpt(),
                        score(scored.repo(), scored.readmeExcerpt() != null && !scored.readmeExcerpt().isBlank(), now),
                        false
                ))
                .sorted(Comparator
                        .comparingDouble((ScoredRepo scored) -> scored.breakdown().totalScore())
                        .reversed()
                        .thenComparing(scored -> scored.repo().fullName()))
                .toList());

        for (int i = 0; i < ranked.size(); i++) {
            ScoredRepo scored = ranked.get(i);
            if (i < 6) {
                ranked.set(i, new ScoredRepo(
                        scored.repo(),
                        scored.languages(),
                        scored.readmeExcerpt(),
                        scored.breakdown(),
                        true
                ));
            }
        }
        return ranked;
    }

    private long daysSincePush(GitHubRepo repo, Instant now) {
        String pushedAt = repo.pushedAt();
        if (pushedAt == null || pushedAt.isBlank()) {
            return 365;
        }
        try {
            Instant pushed = Instant.parse(pushedAt);
            long days = ChronoUnit.DAYS.between(pushed, now);
            return Math.max(0, days);
        } catch (RuntimeException ignored) {
            return 365;
        }
    }
}
