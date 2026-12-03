package com.portfolio.generator.service;

import com.portfolio.generator.dto.PortfolioDtos.*;
import com.portfolio.generator.model.GitHubSnapshot;
import com.portfolio.generator.model.Portfolio;
import com.portfolio.generator.model.Project;
import com.portfolio.generator.model.Template;
import com.portfolio.generator.model.User;
import com.portfolio.generator.repository.GitHubSnapshotRepository;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

import java.util.*;

@Component
public class PortfolioMapper {

    private final JsonHelper json;
    private final GitHubSnapshotRepository snapshotRepository;

    public PortfolioMapper(JsonHelper json, GitHubSnapshotRepository snapshotRepository) {
        this.json = json;
        this.snapshotRepository = snapshotRepository;
    }

    public PortfolioResponse toResponse(Portfolio p) {
        User u = p.getUser();
        Template t = p.getTemplate();

        Map<String, Long> aggregatedLanguages = Map.of();
        if (p.getLastSnapshotId() != null) {
            aggregatedLanguages = snapshotRepository.findById(p.getLastSnapshotId())
                    .map(this::extractAggregatedLanguages)
                    .orElse(Map.of());
        }

        List<ProjectResponse> projectResponses = p.getProjects().stream()
                .sorted(Comparator.comparingInt(Project::getDisplayOrder).thenComparingLong(Project::getId))
                .map(this::toProjectResponse)
                .toList();

        return new PortfolioResponse(
                p.getId(),
                p.getSlug(),
                p.isPublished(),
                p.getPublishedAt(),
                p.getHeadline(),
                p.getSummary(),
                json.readStringList(p.getSkillsJson()),
                p.getAiSource(),
                json.readStringList(p.getEditedFieldsJson()),
                p.getLastSnapshotId(),
                p.getLastSyncedAt(),
                p.getUpdatedAt(),
                new UserResponse(
                        u.getId(),
                        u.getGithubUsername(),
                        u.getDisplayName(),
                        u.getAvatarUrl(),
                        u.getBio(),
                        u.getLocation(),
                        u.getCompany(),
                        u.getBlogUrl(),
                        u.getFollowers(),
                        u.getFollowing(),
                        u.getPublicRepos(),
                        u.getRole().name()
                ),
                new TemplateResponse(
                        t.getId(),
                        t.getName(),
                        t.getDescription(),
                        t.getAccentColor(),
                        t.getLayoutStyle(),
                        t.getPreviewTagline()
                ),
                projectResponses,
                aggregatedLanguages
        );
    }

    public ProjectResponse toProjectResponse(Project pr) {
        return new ProjectResponse(
                pr.getId(),
                pr.getRepoId(),
                pr.getRepoFullName(),
                pr.getTitle(),
                pr.getDescription(),
                pr.getAiHighlights(),
                pr.getRepoUrl(),
                pr.getHomepageUrl(),
                pr.getPrimaryLanguage(),
                json.readLongMap(pr.getLanguagesJson()),
                json.readStringList(pr.getTopicsJson()),
                pr.getStars(),
                pr.getForks(),
                pr.getScore(),
                json.readMap(pr.getScoreBreakdownJson()),
                pr.getDisplayOrder(),
                pr.isHidden(),
                pr.isFeatured(),
                pr.isCustomProject(),
                json.readStringList(pr.getEditedFieldsJson())
        );
    }

    private Map<String, Long> extractAggregatedLanguages(GitHubSnapshot snap) {
        Map<String, Object> wrapper = json.fromJson(snap.getLanguagesJson(), new TypeReference<>() {}, Map.of());
        Object agg = wrapper.get("aggregated");
        if (agg instanceof Map<?, ?> map) {
            Map<String, Long> result = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                if (v instanceof Number n) {
                    result.put(String.valueOf(k), n.longValue());
                }
            });
            return result;
        }
        return Map.of();
    }
}
