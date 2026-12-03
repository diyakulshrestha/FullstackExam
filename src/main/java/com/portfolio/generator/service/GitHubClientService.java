package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.*;
import com.portfolio.generator.model.GitHubSnapshot;
import com.portfolio.generator.repository.GitHubSnapshotRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

@Service
public class GitHubClientService {

    public static final String CACHE_NAME = "githubSnapshots";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final GitHubSnapshotRepository snapshotRepository;
    private final CacheManager cacheManager;
    private final String token;
    private final int maxPages;
    private final int readmeLimit;
    private final boolean allowOfflineDemo;

    public GitHubClientService(
            ObjectMapper objectMapper,
            GitHubSnapshotRepository snapshotRepository,
            CacheManager cacheManager,
            @Value("${app.github.api-url:https://api.github.com}") String apiUrl,
            @Value("${app.github.token:}") String token,
            @Value("${app.github.max-pages:5}") int maxPages,
            @Value("${app.github.readme-limit:8}") int readmeLimit,
            @Value("${app.github.allow-offline-demo:true}") boolean allowOfflineDemo
    ) {
        this.restClient = RestClient.builder()
                .baseUrl(apiUrl)
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "GitHub-Portfolio-Generator/1.0")
                .build();
        this.objectMapper = objectMapper;
        this.snapshotRepository = snapshotRepository;
        this.cacheManager = cacheManager;
        this.token = token;
        this.maxPages = maxPages;
        this.readmeLimit = readmeLimit;
        this.allowOfflineDemo = allowOfflineDemo;
    }

    public GitHubSnapshotBundle fetchOrGetCached(
            String rawUsername,
            boolean forceRefresh,
            Consumer<String> progressStep
    ) {
        String key = rawUsername.trim().toLowerCase(Locale.ROOT);
        Cache cache = cacheManager.getCache(CACHE_NAME);

        if (!forceRefresh && cache != null) {
            GitHubSnapshotBundle cached = cache.get(key, GitHubSnapshotBundle.class);
            if (cached != null) {
                progressStep.accept("Using cached GitHub snapshot for @" + cached.username());
                return new GitHubSnapshotBundle(
                        cached.snapshotId(),
                        cached.username(),
                        cached.profile(),
                        cached.repos(),
                        cached.repoLanguages(),
                        cached.aggregatedLanguages(),
                        cached.readmes(),
                        cached.source(),
                        cached.fetchedAt(),
                        true
                );
            }
        }

        if (!forceRefresh) {
            Optional<GitHubSnapshot> dbSnap = snapshotRepository.findTopByUsernameIgnoreCaseOrderByFetchedAtDesc(key);
            if (dbSnap.isPresent() && dbSnap.get().getExpiresAt().isAfter(Instant.now())) {
                GitHubSnapshotBundle restored = fromEntity(dbSnap.get(), true);
                if (cache != null) {
                    cache.put(key, restored);
                }
                progressStep.accept("Loaded valid GitHub snapshot from store for @" + restored.username());
                return restored;
            }
        }

        GitHubSnapshotBundle fresh = fetchFromGitHubOrFallback(rawUsername.trim(), progressStep);
        if (cache != null) {
            cache.put(key, fresh);
        }
        return fresh;
    }

    private GitHubSnapshotBundle fetchFromGitHubOrFallback(String username, Consumer<String> progressStep) {
        if ("demo".equalsIgnoreCase(username)) {
            progressStep.accept("Generating curated demo snapshot for @demo");
            return persistAndWrap(buildDemoProfile("demo"), buildDemoRepos("demo"),
                    buildDemoLanguages(), buildDemoReadmes(), "DEMO_FALLBACK");
        }

        try {
            progressStep.accept("Fetching GitHub profile for @" + username);
            GitHubProfile profile = fetchProfile(username);

            progressStep.accept("Fetching paginated public repositories");
            List<GitHubRepo> repos = fetchPaginatedRepos(profile.login());

            // Pre-rank by stars + recency to pick top candidates for language & README fetching
            List<GitHubRepo> candidates = repos.stream()
                    .sorted(Comparator
                            .comparingInt(GitHubRepo::stargazersCount).reversed()
                            .thenComparing(GitHubRepo::fork))
                    .limit(readmeLimit)
                    .toList();

            progressStep.accept("Fetching repository languages for top " + candidates.size() + " repositories");
            Map<String, Map<String, Long>> repoLanguages = new LinkedHashMap<>();
            Map<String, Long> aggregatedLanguages = new LinkedHashMap<>();
            for (GitHubRepo repo : candidates) {
                Map<String, Long> langs = fetchRepoLanguages(profile.login(), repo.name());
                if (langs.isEmpty() && repo.language() != null && !repo.language().isBlank()) {
                    langs = Map.of(repo.language(), Math.max(1000L, repo.sizeKb() * 100L));
                }
                repoLanguages.put(repo.name(), langs);
                langs.forEach((k, v) -> aggregatedLanguages.merge(k, v, Long::sum));
            }
            // Also include primary languages from remaining repos if aggregated is sparse
            for (GitHubRepo repo : repos) {
                if (repo.language() != null && !repo.language().isBlank() && !aggregatedLanguages.containsKey(repo.language())) {
                    aggregatedLanguages.merge(repo.language(), 500L, Long::sum);
                }
            }

            progressStep.accept("Fetching selected READMEs for top candidates");
            Map<String, String> readmes = new LinkedHashMap<>();
            for (GitHubRepo repo : candidates) {
                String readme = fetchReadme(profile.login(), repo.name());
                if (!readme.isBlank()) {
                    readmes.put(repo.name(), readme);
                }
            }

            return persistAndWrap(profile, repos, repoLanguages, aggregatedLanguages, readmes, "GITHUB_API");
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw new IllegalArgumentException("GitHub user '" + username + "' was not found (404).");
            }
            if (allowOfflineDemo) {
                progressStep.accept("GitHub API rate-limited or unavailable; using deterministic fallback for @" + username);
                return persistAndWrap(buildDemoProfile(username), buildDemoRepos(username),
                        buildDemoLanguages(), buildDemoReadmes(), "DEMO_FALLBACK");
            }
            throw e;
        } catch (Exception e) {
            if (allowOfflineDemo) {
                progressStep.accept("Network/GitHub API unavailable; using deterministic fallback for @" + username);
                return persistAndWrap(buildDemoProfile(username), buildDemoRepos(username),
                        buildDemoLanguages(), buildDemoReadmes(), "DEMO_FALLBACK");
            }
            throw new IllegalStateException("Failed to fetch GitHub data for " + username + ": " + e.getMessage(), e);
        }
    }

    private GitHubProfile fetchProfile(String username) {
        Map<String, Object> map = getJson("/users/" + username, new TypeReference<>() {});
        return new GitHubProfile(
                str(map.get("login"), username),
                str(map.get("name"), username),
                str(map.get("email"), ""),
                str(map.get("avatar_url"), ""),
                str(map.get("bio"), ""),
                str(map.get("location"), ""),
                str(map.get("company"), ""),
                str(map.get("blog"), ""),
                num(map.get("followers")),
                num(map.get("following")),
                num(map.get("public_repos"))
        );
    }

    private List<GitHubRepo> fetchPaginatedRepos(String username) {
        List<GitHubRepo> all = new ArrayList<>();
        for (int page = 1; page <= maxPages; page++) {
            final int p = page;
            List<Map<String, Object>> pageItems = getJson(
                    "/users/" + username + "/repos?per_page=100&sort=updated&page=" + p,
                    new TypeReference<>() {}
            );
            if (pageItems == null || pageItems.isEmpty()) {
                break;
            }
            for (Map<String, Object> m : pageItems) {
                all.add(mapRepo(m));
            }
            if (pageItems.size() < 100) {
                break;
            }
        }
        return all;
    }

    private Map<String, Long> fetchRepoLanguages(String owner, String repo) {
        try {
            Map<String, Number> raw = getJson("/repos/" + owner + "/" + repo + "/languages", new TypeReference<>() {});
            Map<String, Long> result = new LinkedHashMap<>();
            if (raw != null) {
                raw.forEach((k, v) -> result.put(k, v.longValue()));
            }
            return result;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String fetchReadme(String owner, String repo) {
        try {
            RestClient.RequestHeadersSpec<?> req = restClient.get()
                    .uri("/repos/" + owner + "/" + repo + "/readme")
                    .header(HttpHeaders.ACCEPT, "application/vnd.github.raw+json");
            if (token != null && !token.isBlank()) {
                req = req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            }
            String body = req.retrieve().body(String.class);
            if (body == null) return "";
            return body.length() > 3000 ? body.substring(0, 3000) : body;
        } catch (Exception e) {
            return "";
        }
    }

    private <T> T getJson(String uri, TypeReference<T> typeRef) {
        RestClient.RequestHeadersSpec<?> req = restClient.get().uri(uri);
        if (token != null && !token.isBlank()) {
            req = req.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        String raw = req.retrieve().body(String.class);
        try {
            return objectMapper.readValue(raw, typeRef);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse GitHub response for " + uri, e);
        }
    }

    private GitHubRepo mapRepo(Map<String, Object> m) {
        @SuppressWarnings("unchecked")
        List<String> topics = m.get("topics") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        return new GitHubRepo(
                ((Number) m.getOrDefault("id", 0)).longValue(),
                str(m.get("name"), ""),
                str(m.get("full_name"), ""),
                str(m.get("description"), ""),
                str(m.get("html_url"), ""),
                str(m.get("homepage"), ""),
                str(m.get("language"), ""),
                topics,
                num(m.get("stargazers_count")),
                num(m.get("forks_count")),
                Boolean.TRUE.equals(m.get("fork")),
                Boolean.TRUE.equals(m.get("archived")),
                str(m.get("pushed_at"), ""),
                str(m.get("updated_at"), ""),
                num(m.get("size"))
        );
    }

    private GitHubSnapshotBundle persistAndWrap(
            GitHubProfile profile,
            List<GitHubRepo> repos,
            Map<String, Map<String, Long>> repoLanguages,
            Map<String, String> readmes,
            String source
    ) {
        Map<String, Long> aggregated = new LinkedHashMap<>();
        repoLanguages.values().forEach(m -> m.forEach((k, v) -> aggregated.merge(k, v, Long::sum)));
        return persistAndWrap(profile, repos, repoLanguages, aggregated, readmes, source);
    }

    private GitHubSnapshotBundle persistAndWrap(
            GitHubProfile profile,
            List<GitHubRepo> repos,
            Map<String, Map<String, Long>> repoLanguages,
            Map<String, Long> aggregatedLanguages,
            Map<String, String> readmes,
            String source
    ) {
        Instant now = Instant.now();
        GitHubSnapshot entity = new GitHubSnapshot();
        entity.setUsername(profile.login());
        entity.setProfileJson(writeJson(profile));
        entity.setReposJson(writeJson(repos));
        entity.setLanguagesJson(writeJson(Map.of("perRepo", repoLanguages, "aggregated", aggregatedLanguages)));
        entity.setReadmesJson(writeJson(readmes));
        entity.setRepoCount(repos.size());
        entity.setTotalStars(repos.stream().mapToInt(GitHubRepo::stargazersCount).sum());
        entity.setSource(source);
        entity.setFetchedAt(now);
        entity.setExpiresAt(now.plus(Duration.ofMinutes(30)));
        GitHubSnapshot saved = snapshotRepository.save(entity);

        return new GitHubSnapshotBundle(
                saved.getId(),
                profile.login(),
                profile,
                repos,
                repoLanguages,
                aggregatedLanguages,
                readmes,
                source,
                now,
                false
        );
    }

    private GitHubSnapshotBundle fromEntity(GitHubSnapshot snap, boolean cacheHit) {
        try {
            GitHubProfile profile = objectMapper.readValue(snap.getProfileJson(), GitHubProfile.class);
            List<GitHubRepo> repos = objectMapper.readValue(snap.getReposJson(), new TypeReference<>() {});
            Map<String, Object> langWrapper = objectMapper.readValue(snap.getLanguagesJson(), new TypeReference<>() {});
            @SuppressWarnings("unchecked")
            Map<String, Map<String, Long>> perRepo = objectMapper.convertValue(
                    langWrapper.getOrDefault("perRepo", Map.of()),
                    new TypeReference<>() {}
            );
            @SuppressWarnings("unchecked")
            Map<String, Long> aggregated = objectMapper.convertValue(
                    langWrapper.getOrDefault("aggregated", Map.of()),
                    new TypeReference<>() {}
            );
            Map<String, String> readmes = objectMapper.readValue(snap.getReadmesJson(), new TypeReference<>() {});
            return new GitHubSnapshotBundle(
                    snap.getId(),
                    snap.getUsername(),
                    profile,
                    repos,
                    perRepo,
                    aggregated,
                    readmes,
                    snap.getSource(),
                    snap.getFetchedAt(),
                    cacheHit
            );
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize GitHubSnapshot " + snap.getId(), e);
        }
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }

    private String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private int num(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private GitHubProfile buildDemoProfile(String username) {
        String display = "demo".equalsIgnoreCase(username) ? "Aarav Mehta" : username;
        return new GitHubProfile(
                username,
                display,
                username + "@example.dev",
                "https://avatars.githubusercontent.com/u/9919?v=4",
                "Distributed systems & developer tooling engineer building resilient Spring Boot & TypeScript platforms.",
                "Bengaluru, India",
                "Angaar Labs",
                "https://github.com/" + username,
                420,
                64,
                18
        );
    }

    private List<GitHubRepo> buildDemoRepos(String username) {
        String now = Instant.now().minus(Duration.ofDays(4)).toString();
        String monthAgo = Instant.now().minus(Duration.ofDays(35)).toString();
        return List.of(
                new GitHubRepo(1001L, "pulse-gateway", username + "/pulse-gateway",
                        "High-throughput API gateway with adaptive rate limiting and circuit breaking in Spring Boot.",
                        "https://github.com/" + username + "/pulse-gateway", "", "Java",
                        List.of("spring-boot", "api-gateway", "resilience4j", "kafka"), 312, 48, false, false, now, now, 4200),
                new GitHubRepo(1002L, "vectordb-lite", username + "/vectordb-lite",
                        "Embeddable HNSW vector similarity engine with memory-mapped segments.",
                        "https://github.com/" + username + "/vectordb-lite", "", "Rust",
                        List.of("vector-search", "hnsw", "rust", "embeddings"), 245, 31, false, false, now, now, 3100),
                new GitHubRepo(1003L, "schema-forge", username + "/schema-forge",
                        "Zero-downtime PostgreSQL migration planner and drift detector for CI pipelines.",
                        "https://github.com/" + username + "/schema-forge", "", "TypeScript",
                        List.of("postgresql", "migrations", "cli", "devtools"), 178, 22, false, false, monthAgo, monthAgo, 1800),
                new GitHubRepo(1004L, "otel-lens", username + "/otel-lens",
                        "Lightweight OpenTelemetry trace visualizer and latency flamegraph explorer.",
                        "https://github.com/" + username + "/otel-lens", "", "Go",
                        List.of("opentelemetry", "observability", "tracing"), 134, 19, false, false, monthAgo, monthAgo, 2100),
                new GitHubRepo(1005L, "resume-tex-engine", username + "/resume-tex-engine",
                        "Deterministic one-page PDF résumé renderer with strict layout budgeting.",
                        "https://github.com/" + username + "/resume-tex-engine", "", "Java",
                        List.of("pdfbox", "resume", "typography"), 96, 14, false, false, now, now, 950),
                new GitHubRepo(1006L, "cache-mesh", username + "/cache-mesh",
                        "Multi-tier Caffeine + Redis cache invalidation bus with metrics.",
                        "https://github.com/" + username + "/cache-mesh", "", "Java",
                        List.of("caffeine", "redis", "caching"), 84, 11, false, false, monthAgo, monthAgo, 1100),
                new GitHubRepo(1007L, "dotfiles-nvim", username + "/dotfiles-nvim",
                        "Reproducible Neovim + tmux + zsh workstation setup.",
                        "https://github.com/" + username + "/dotfiles-nvim", "", "Lua",
                        List.of("neovim", "dotfiles"), 42, 7, false, false, monthAgo, monthAgo, 300),
                new GitHubRepo(1008L, "sample-fork", username + "/sample-fork",
                        "Forked utility experiment.",
                        "https://github.com/" + username + "/sample-fork", "", "Python",
                        List.of(), 2, 0, true, false, monthAgo, monthAgo, 120)
        );
    }

    private Map<String, Map<String, Long>> buildDemoLanguages() {
        return Map.of(
                "pulse-gateway", Map.of("Java", 185000L, "Shell", 4200L),
                "vectordb-lite", Map.of("Rust", 142000L, "Python", 8500L),
                "schema-forge", Map.of("TypeScript", 96000L, "SQL", 18000L),
                "otel-lens", Map.of("Go", 88000L, "TypeScript", 24000L),
                "resume-tex-engine", Map.of("Java", 54000L),
                "cache-mesh", Map.of("Java", 49000L)
        );
    }

    private Map<String, String> buildDemoReadmes() {
        return Map.of(
                "pulse-gateway", "# Pulse Gateway\nSub-millisecond routing with token-bucket rate limiting and Prometheus telemetry.",
                "vectordb-lite", "# VectorDB Lite\nIn-process ANN search supporting cosine and L2 distance with zero external services.",
                "schema-forge", "# Schema Forge\nDetects lock-heavy DDL statements before they reach production.",
                "otel-lens", "# OTel Lens\nInspect distributed spans and p99 tail latencies locally.",
                "resume-tex-engine", "# Resume Engine\nGuarantees single-page PDF output with automatic content density scaling.",
                "cache-mesh", "# Cache Mesh\nSynchronizes local Caffeine caches across Spring Boot replicas."
        );
    }
}
