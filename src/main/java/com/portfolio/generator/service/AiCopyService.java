package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@Service
public class AiCopyService {

    public record GeneratedCopy(
            String headline,
            String summary,
            Map<String, String> projectHighlights,
            String source
    ) {}

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiUrl;
    private final String apiKey;
    private final String model;

    public AiCopyService(
            ObjectMapper objectMapper,
            @Value("${app.ai.api-url:}") String apiUrl,
            @Value("${app.ai.api-key:}") String apiKey,
            @Value("${app.ai.model:gpt-4o-mini}") String model
    ) {
        this.restClient = RestClient.builder().build();
        this.objectMapper = objectMapper;
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.model = model;
    }

    public GeneratedCopy generatePortfolioCopy(
            GitHubProfile profile,
            List<ScoredRepo> featuredRepos,
            Map<String, Long> aggregatedLanguages
    ) {
        if (apiUrl != null && !apiUrl.isBlank() && apiKey != null && !apiKey.isBlank()) {
            try {
                GeneratedCopy aiCopy = callAiApi(profile, featuredRepos, aggregatedLanguages);
                if (isValid(aiCopy, featuredRepos)) {
                    return aiCopy;
                }
            } catch (Exception ignored) {
                // Fall through to deterministic offline copy generator
            }
        }
        GeneratedCopy fallback = generateOfflineFallback(profile, featuredRepos, aggregatedLanguages);
        if (!isValid(fallback, featuredRepos)) {
            throw new IllegalStateException("Generated copy failed validation");
        }
        return fallback;
    }

    public boolean isValid(GeneratedCopy copy, List<ScoredRepo> featuredRepos) {
        if (copy == null) return false;
        if (copy.headline() == null || copy.headline().isBlank() || copy.headline().length() > 300) return false;
        if (copy.summary() == null || copy.summary().length() < 20 || copy.summary().length() > 2500) return false;
        if (copy.headline().contains("TODO") || copy.summary().contains("TODO")) return false;
        for (ScoredRepo sr : featuredRepos) {
            String h = copy.projectHighlights().get(sr.repo().name());
            if (h == null || h.isBlank() || h.length() > 2500) {
                return false;
            }
        }
        return true;
    }

    private GeneratedCopy callAiApi(
            GitHubProfile profile,
            List<ScoredRepo> featuredRepos,
            Map<String, Long> aggregatedLanguages
    ) {
        List<String> topLangs = aggregatedLanguages.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(Map.Entry::getKey)
                .toList();

        StringBuilder repoSummary = new StringBuilder();
        for (ScoredRepo sr : featuredRepos) {
            repoSummary.append("- ").append(sr.repo().name())
                    .append(" (").append(sr.repo().language() != null ? sr.repo().language() : "Multi").append(", ")
                    .append(sr.repo().stargazersCount()).append(" stars): ")
                    .append(sr.repo().description() != null ? sr.repo().description() : "No description");
            if (sr.readmeExcerpt() != null && !sr.readmeExcerpt().isBlank()) {
                String excerpt = sr.readmeExcerpt().replaceAll("\\s+", " ");
                if (excerpt.length() > 240) excerpt = excerpt.substring(0, 240);
                repoSummary.append(" | README: ").append(excerpt);
            }
            repoSummary.append("\n");
        }

        String prompt = """
                Return ONLY valid JSON with keys: "headline" (<=120 chars), "summary" (2-3 concise sentences), and "projectHighlights" (map of repoName -> 1-2 sentence highlight).
                Developer: %s (@%s), Bio: %s, Top Languages: %s.
                Featured Repositories:
                %s
                """.formatted(
                profile.name() != null ? profile.name() : profile.login(),
                profile.login(),
                profile.bio() != null ? profile.bio() : "Software Engineer",
                String.join(", ", topLangs),
                repoSummary
        );

        Map<String, Object> body = Map.of(
                "model", model,
                "temperature", 0.4,
                "messages", List.of(
                        Map.of("role", "system", "content", "You are a technical portfolio copywriter. Output strict JSON only."),
                        Map.of("role", "user", "content", prompt)
                )
        );

        String response = restClient.post()
                .uri(apiUrl)
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(String.class);

        Map<String, Object> root = objectMapper.readValue(response, new TypeReference<>() {});
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> choices = (List<Map<String, Object>>) root.get("choices");
        @SuppressWarnings("unchecked")
        Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
        String content = String.valueOf(message.get("content")).trim();
        if (content.startsWith("```")) {
            content = content.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "");
        }
        Map<String, Object> parsed = objectMapper.readValue(content, new TypeReference<>() {});
        String headline = String.valueOf(parsed.get("headline"));
        String summary = String.valueOf(parsed.get("summary"));
        @SuppressWarnings("unchecked")
        Map<String, String> highlights = (Map<String, String>) parsed.get("projectHighlights");
        return new GeneratedCopy(headline, summary, highlights, "AI_API");
    }

    public GeneratedCopy generateOfflineFallback(
            GitHubProfile profile,
            List<ScoredRepo> featuredRepos,
            Map<String, Long> aggregatedLanguages
    ) {
        String displayName = (profile.name() != null && !profile.name().isBlank())
                ? profile.name() : profile.login();

        List<String> topLangs = aggregatedLanguages.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(4)
                .map(Map.Entry::getKey)
                .toList();

        String langPhrase = topLangs.isEmpty() ? "Full-Stack Software" : String.join(" & ", topLangs.stream().limit(2).toList());
        String headline = displayName + " — " + langPhrase + " Engineer & Open-Source Builder";
        if (headline.length() > 140) {
            headline = headline.substring(0, 137) + "...";
        }

        int totalStars = featuredRepos.stream().mapToInt(s -> s.repo().stargazersCount()).sum();
        String bioPart = (profile.bio() != null && !profile.bio().isBlank())
                ? profile.bio().trim() + " "
                : "";
        String langList = topLangs.isEmpty() ? "modern software engineering" : String.join(", ", topLangs);

        String summary = String.format(
                "%sBuilds production-grade systems and developer tools with %s across %d public repositories (%d+ stars across featured work). Focused on clean architecture, maintainable code, and measurable engineering impact.",
                bioPart,
                langList,
                Math.max(profile.publicRepos(), featuredRepos.size()),
                totalStars
        );

        Map<String, String> highlights = new LinkedHashMap<>();
        for (ScoredRepo sr : featuredRepos) {
            GitHubRepo r = sr.repo();
            String desc = (r.description() != null && !r.description().isBlank())
                    ? r.description().trim()
                    : "Engineered " + r.name() + " with a focus on reliability and clean modular design.";
            if (!desc.endsWith(".")) {
                desc += ".";
            }
            String lang = (r.language() != null && !r.language().isBlank()) ? r.language() : "Multi-language";
            String metric = String.format(" Built in %s (%d stars, %d forks; impact score %.1f/100).",
                    lang, r.stargazersCount(), r.forksCount(), sr.breakdown().totalScore());
            String readmeNote = extractReadmeFirstSentence(sr.readmeExcerpt());
            String combined = desc + metric + (readmeNote.isEmpty() ? "" : " " + readmeNote);
            if (combined.length() > 600) {
                combined = combined.substring(0, 597) + "...";
            }
            highlights.put(r.name(), combined);
        }

        return new GeneratedCopy(headline, summary, highlights, "OFFLINE_FALLBACK");
    }

    private String extractReadmeFirstSentence(String readme) {
        if (readme == null || readme.isBlank()) return "";
        String[] lines = readme.split("\\R");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!") || trimmed.startsWith("[!") || trimmed.startsWith("<")) {
                continue;
            }
            trimmed = trimmed.replaceAll("[`*_]", "").trim();
            if (trimmed.length() >= 25) {
                if (trimmed.length() > 180) {
                    return trimmed.substring(0, 177) + "...";
                }
                return trimmed.endsWith(".") ? trimmed : trimmed + ".";
            }
        }
        return "";
    }
}
