package com.portfolio.generator.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public class PortfolioDtos {

    public record GenerateRequest(
            @NotBlank(message = "GitHub username is required")
            @Pattern(regexp = "^[a-zA-Z0-9-]{1,39}$", message = "Invalid GitHub username format")
            String username,
            String templateId,
            boolean forceRefresh
    ) {}

    public record GenerateJobResponse(
            String jobId,
            String username,
            String status
    ) {}

    public record PatchPortfolioRequest(
            @Size(max = 120)
            @Pattern(regexp = "^[a-z0-9-]+$", message = "Slug must contain lowercase letters, numbers, and hyphens only")
            String slug,
            String templateId,
            Boolean published,
            @Size(max = 300)
            String headline,
            @Size(max = 2500)
            String summary,
            List<String> skills
    ) {}

    public record PatchProjectRequest(
            @Size(max = 200)
            String title,
            @Size(max = 1200)
            String description,
            @Size(max = 2500)
            String aiHighlights,
            @Size(max = 500)
            String repoUrl,
            @Size(max = 500)
            String homepageUrl,
            @Size(max = 80)
            String primaryLanguage,
            Boolean hidden,
            Boolean featured,
            Integer displayOrder
    ) {}

    public record CreateCustomProjectRequest(
            @NotBlank(message = "Title is required")
            @Size(max = 200)
            String title,
            @Size(max = 1200)
            String description,
            @Size(max = 2500)
            String aiHighlights,
            @Size(max = 500)
            String repoUrl,
            @Size(max = 500)
            String homepageUrl,
            @Size(max = 80)
            String primaryLanguage,
            List<String> topics
    ) {}

    public record ReorderProjectsRequest(
            List<Long> projectIds
    ) {}

    public record ProjectResponse(
            Long id,
            Long repoId,
            String repoFullName,
            String title,
            String description,
            String aiHighlights,
            String repoUrl,
            String homepageUrl,
            String primaryLanguage,
            Map<String, Long> languages,
            List<String> topics,
            int stars,
            int forks,
            double score,
            Map<String, Object> scoreBreakdown,
            int displayOrder,
            boolean hidden,
            boolean featured,
            boolean customProject,
            List<String> editedFields
    ) {}

    public record TemplateResponse(
            String id,
            String name,
            String description,
            String accentColor,
            String layoutStyle,
            String previewTagline
    ) {}

    public record UserResponse(
            Long id,
            String githubUsername,
            String displayName,
            String avatarUrl,
            String bio,
            String location,
            String company,
            String blogUrl,
            int followers,
            int following,
            int publicRepos,
            String role
    ) {}

    public record PortfolioResponse(
            Long id,
            String slug,
            boolean published,
            Instant publishedAt,
            String headline,
            String summary,
            List<String> skills,
            String aiSource,
            List<String> editedFields,
            Long lastSnapshotId,
            Instant lastSyncedAt,
            Instant updatedAt,
            UserResponse user,
            TemplateResponse template,
            List<ProjectResponse> projects,
            Map<String, Long> aggregatedLanguages
    ) {}
}
