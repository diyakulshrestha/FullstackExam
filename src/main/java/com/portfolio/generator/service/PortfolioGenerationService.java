package com.portfolio.generator.service;

import com.portfolio.generator.dto.GitHubData.*;
import com.portfolio.generator.dto.PortfolioDtos.*;
import com.portfolio.generator.model.*;
import com.portfolio.generator.repository.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class PortfolioGenerationService {

    private static final int MAX_STORED_REPOS = 12;

    private final GitHubClientService gitHubClientService;
    private final RepoScoringService repoScoringService;
    private final AiCopyService aiCopyService;
    private final JobEventService jobEventService;
    private final UserRepository userRepository;
    private final PortfolioRepository portfolioRepository;
    private final ProjectRepository projectRepository;
    private final TemplateRepository templateRepository;
    private final JsonHelper json;

    public PortfolioGenerationService(
            GitHubClientService gitHubClientService,
            RepoScoringService repoScoringService,
            AiCopyService aiCopyService,
            JobEventService jobEventService,
            UserRepository userRepository,
            PortfolioRepository portfolioRepository,
            ProjectRepository projectRepository,
            TemplateRepository templateRepository,
            JsonHelper json
    ) {
        this.gitHubClientService = gitHubClientService;
        this.repoScoringService = repoScoringService;
        this.aiCopyService = aiCopyService;
        this.jobEventService = jobEventService;
        this.userRepository = userRepository;
        this.portfolioRepository = portfolioRepository;
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.json = json;
    }

    @Async
    public void runGenerationJob(String jobId, GenerateRequest request) {
        try {
            jobEventService.emit(jobId, "started", 5,
                    "Starting portfolio generation for @" + request.username(),
                    Map.of("username", request.username()));

            GitHubSnapshotBundle snapshot = gitHubClientService.fetchOrGetCached(
                    request.username(),
                    request.forceRefresh(),
                    msg -> jobEventService.emit(jobId, "fetching", 30, msg, Map.of("username", request.username()))
            );

            jobEventService.emit(jobId, "ranking", 55,
                    "Scoring " + snapshot.repos().size() + " repositories and selecting top 6 featured projects",
                    Map.of("repoCount", snapshot.repos().size(), "cacheHit", snapshot.cacheHit()));

            List<ScoredRepo> ranked = repoScoringService.rankAndSelectFeatured(
                    snapshot.repos(),
                    snapshot.repoLanguages(),
                    snapshot.readmes()
            );
            List<ScoredRepo> featured = ranked.stream().filter(ScoredRepo::featured).toList();
            List<ScoredRepo> toStore = ranked.stream().limit(MAX_STORED_REPOS).toList();

            jobEventService.emit(jobId, "generating_copy", 75,
                    "Generating and validating portfolio copy",
                    Map.of("featuredCount", featured.size()));

            AiCopyService.GeneratedCopy copy = aiCopyService.generatePortfolioCopy(
                    snapshot.profile(),
                    featured,
                    snapshot.aggregatedLanguages()
            );

            jobEventService.emit(jobId, "saving", 90,
                    "Persisting portfolio and preserving any manual creator edits",
                    Map.of());

            Portfolio saved = upsertPortfolio(snapshot, toStore, copy, request.templateId());

            jobEventService.emit(jobId, "completed", 100,
                    "Portfolio ready at /u/" + saved.getSlug(),
                    Map.of(
                            "portfolioId", saved.getId(),
                            "slug", saved.getSlug(),
                            "cacheHit", snapshot.cacheHit(),
                            "source", snapshot.source(),
                            "aiSource", saved.getAiSource()
                    ));
        } catch (Exception e) {
            jobEventService.emit(jobId, "failed", 100,
                    e.getMessage() != null ? e.getMessage() : "Generation failed",
                    Map.of("error", e.getClass().getSimpleName()));
        }
    }

    @Transactional
    public Portfolio upsertPortfolio(
            GitHubSnapshotBundle snapshot,
            List<ScoredRepo> rankedRepos,
            AiCopyService.GeneratedCopy copy,
            String requestedTemplateId
    ) {
        GitHubProfile gp = snapshot.profile();
        User user = userRepository.findByGithubUsernameIgnoreCase(gp.login())
                .orElseGet(User::new);
        user.setGithubUsername(gp.login());
        user.setDisplayName(gp.name() != null && !gp.name().isBlank() ? gp.name() : gp.login());
        user.setEmail(gp.email());
        user.setAvatarUrl(gp.avatarUrl());
        user.setBio(gp.bio());
        user.setLocation(gp.location());
        user.setCompany(gp.company());
        user.setBlogUrl(gp.blog());
        user.setFollowers(gp.followers());
        user.setFollowing(gp.following());
        user.setPublicRepos(gp.publicRepos());
        user = userRepository.save(user);

        Portfolio portfolio = portfolioRepository.findByUserGithubUsernameIgnoreCase(gp.login())
                .orElse(null);

        boolean isNew = (portfolio == null);
        if (isNew) {
            portfolio = new Portfolio();
            portfolio.setUser(user);
            portfolio.setSlug(generateUniqueSlug(gp.login()));
            String tplId = (requestedTemplateId != null && !requestedTemplateId.isBlank())
                    ? requestedTemplateId : "minimal-editorial";
            Template template = templateRepository.findById(tplId)
                    .orElseGet(() -> templateRepository.findById("minimal-editorial").orElseThrow());
            portfolio.setTemplate(template);
        }

        Set<String> editedPortfolioFields = json.readStringSet(portfolio.getEditedFieldsJson());

        if (!editedPortfolioFields.contains("templateId") && requestedTemplateId != null && !requestedTemplateId.isBlank()) {
            templateRepository.findById(requestedTemplateId).ifPresent(portfolio::setTemplate);
        }
        if (!editedPortfolioFields.contains("headline")) {
            portfolio.setHeadline(copy.headline());
        }
        if (!editedPortfolioFields.contains("summary")) {
            portfolio.setSummary(copy.summary());
        }
        if (!editedPortfolioFields.contains("skills")) {
            List<String> topSkills = snapshot.aggregatedLanguages().entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                    .limit(8)
                    .map(Map.Entry::getKey)
                    .toList();
            portfolio.setSkillsJson(json.toJson(topSkills));
        }

        portfolio.setAiSource(copy.source());
        portfolio.setLastSnapshotId(snapshot.snapshotId());
        portfolio.setLastSyncedAt(Instant.now());

        // Map existing projects by repoId or repoFullName so manual edits survive resync
        Map<Long, Project> existingByRepoId = new HashMap<>();
        Map<String, Project> existingByFullName = new HashMap<>();
        int maxExistingOrder = -1;
        for (Project p : portfolio.getProjects()) {
            if (p.getRepoId() != null) existingByRepoId.put(p.getRepoId(), p);
            if (p.getRepoFullName() != null) existingByFullName.put(p.getRepoFullName().toLowerCase(Locale.ROOT), p);
            maxExistingOrder = Math.max(maxExistingOrder, p.getDisplayOrder());
        }

        List<Project> merged = new ArrayList<>();
        Set<Long> matchedIds = new HashSet<>();

        int idx = 0;
        for (ScoredRepo sr : rankedRepos) {
            GitHubRepo r = sr.repo();
            Project proj = existingByRepoId.get(r.id());
            if (proj == null && r.fullName() != null) {
                proj = existingByFullName.get(r.fullName().toLowerCase(Locale.ROOT));
            }

            if (proj == null) {
                proj = new Project();
                proj.setPortfolio(portfolio);
                proj.setRepoId(r.id());
                proj.setRepoFullName(r.fullName());
                proj.setTitle(r.name());
                proj.setDescription(r.description() != null ? r.description() : "");
                proj.setAiHighlights(copy.projectHighlights().getOrDefault(r.name(),
                        r.description() != null ? r.description() : "Open-source repository."));
                proj.setDisplayOrder(isNew ? idx : (++maxExistingOrder));
                proj.setFeatured(sr.featured());
                proj.setHidden(!sr.featured());
            } else {
                matchedIds.add(proj.getId());
                Set<String> edited = json.readStringSet(proj.getEditedFieldsJson());
                if (!edited.contains("title")) {
                    proj.setTitle(r.name());
                }
                if (!edited.contains("description")) {
                    proj.setDescription(r.description() != null ? r.description() : "");
                }
                if (!edited.contains("aiHighlights")) {
                    String newHighlight = copy.projectHighlights().get(r.name());
                    if (newHighlight != null && !newHighlight.isBlank()) {
                        proj.setAiHighlights(newHighlight);
                    }
                }
                if (!edited.contains("featured")) {
                    proj.setFeatured(sr.featured());
                }
                if (!edited.contains("hidden")) {
                    proj.setHidden(!sr.featured());
                }
                if (!edited.contains("displayOrder")) {
                    proj.setDisplayOrder(idx);
                }
            }

            // Always refresh live GitHub telemetry
            proj.setRepoUrl(r.htmlUrl());
            proj.setHomepageUrl(r.homepage());
            proj.setPrimaryLanguage(r.language());
            proj.setLanguagesJson(json.toJson(sr.languages()));
            proj.setTopicsJson(json.toJson(r.topics() != null ? r.topics() : List.of()));
            proj.setStars(r.stargazersCount());
            proj.setForks(r.forksCount());
            proj.setScore(sr.breakdown().totalScore());
            proj.setScoreBreakdownJson(json.toJson(sr.breakdown()));

            merged.add(proj);
            idx++;
        }

        // Preserve all custom projects and any unmatched existing projects
        for (Project existing : portfolio.getProjects()) {
            if (existing.isCustomProject() || (existing.getId() != null && !matchedIds.contains(existing.getId()))) {
                merged.add(existing);
            }
        }

        merged.sort(Comparator.comparingInt(Project::getDisplayOrder));
        portfolio.getProjects().clear();
        portfolio.getProjects().addAll(merged);

        return portfolioRepository.save(portfolio);
    }

    @Transactional
    public Portfolio patchPortfolio(Long portfolioId, PatchPortfolioRequest req) {
        Portfolio p = portfolioRepository.findById(portfolioId)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + portfolioId));

        Set<String> edited = json.readStringSet(p.getEditedFieldsJson());

        if (req.slug() != null && !req.slug().isBlank()) {
            String normalized = req.slug().trim().toLowerCase(Locale.ROOT);
            if (portfolioRepository.existsBySlugIgnoreCaseAndIdNot(normalized, portfolioId)) {
                throw new IllegalArgumentException("Slug '" + normalized + "' is already taken.");
            }
            p.setSlug(normalized);
            edited.add("slug");
        }
        if (req.templateId() != null && !req.templateId().isBlank()) {
            Template tpl = templateRepository.findById(req.templateId())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown template: " + req.templateId()));
            p.setTemplate(tpl);
            edited.add("templateId");
        }
        if (req.published() != null) {
            p.setPublished(req.published());
            if (req.published() && p.getPublishedAt() == null) {
                p.setPublishedAt(Instant.now());
            }
        }
        if (req.headline() != null) {
            p.setHeadline(req.headline());
            edited.add("headline");
        }
        if (req.summary() != null) {
            p.setSummary(req.summary());
            edited.add("summary");
        }
        if (req.skills() != null) {
            p.setSkillsJson(json.toJson(req.skills()));
            edited.add("skills");
        }

        p.setEditedFieldsJson(json.toJson(edited));
        return portfolioRepository.save(p);
    }

    @Transactional
    public Portfolio patchProject(Long portfolioId, Long projectId, PatchProjectRequest req) {
        Portfolio p = portfolioRepository.findById(portfolioId)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + portfolioId));

        Project proj = p.getProjects().stream()
                .filter(pr -> Objects.equals(pr.getId(), projectId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));

        Set<String> edited = json.readStringSet(proj.getEditedFieldsJson());

        if (req.title() != null) {
            proj.setTitle(req.title());
            edited.add("title");
        }
        if (req.description() != null) {
            proj.setDescription(req.description());
            edited.add("description");
        }
        if (req.aiHighlights() != null) {
            proj.setAiHighlights(req.aiHighlights());
            edited.add("aiHighlights");
        }
        if (req.repoUrl() != null) {
            proj.setRepoUrl(req.repoUrl());
            edited.add("repoUrl");
        }
        if (req.homepageUrl() != null) {
            proj.setHomepageUrl(req.homepageUrl());
            edited.add("homepageUrl");
        }
        if (req.primaryLanguage() != null) {
            proj.setPrimaryLanguage(req.primaryLanguage());
            edited.add("primaryLanguage");
        }
        if (req.hidden() != null) {
            proj.setHidden(req.hidden());
            edited.add("hidden");
        }
        if (req.featured() != null) {
            proj.setFeatured(req.featured());
            edited.add("featured");
        }
        if (req.displayOrder() != null) {
            proj.setDisplayOrder(req.displayOrder());
            edited.add("displayOrder");
        }

        proj.setEditedFieldsJson(json.toJson(edited));
        projectRepository.save(proj);
        return portfolioRepository.save(p);
    }

    @Transactional
    public Portfolio addCustomProject(Long portfolioId, CreateCustomProjectRequest req) {
        Portfolio p = portfolioRepository.findById(portfolioId)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + portfolioId));

        int maxOrder = p.getProjects().stream().mapToInt(Project::getDisplayOrder).max().orElse(-1);

        Project custom = new Project();
        custom.setPortfolio(p);
        custom.setTitle(req.title());
        custom.setDescription(req.description() != null ? req.description() : "");
        custom.setAiHighlights(req.aiHighlights() != null ? req.aiHighlights() : req.description());
        custom.setRepoUrl(req.repoUrl());
        custom.setHomepageUrl(req.homepageUrl());
        custom.setPrimaryLanguage(req.primaryLanguage() != null ? req.primaryLanguage() : "Custom");
        custom.setTopicsJson(json.toJson(req.topics() != null ? req.topics() : List.of()));
        custom.setDisplayOrder(maxOrder + 1);
        custom.setHidden(false);
        custom.setFeatured(true);
        custom.setCustomProject(true);
        custom.setScore(100.0);
        custom.setEditedFieldsJson(json.toJson(List.of("title", "description", "aiHighlights", "hidden", "featured", "displayOrder")));

        p.getProjects().add(custom);
        return portfolioRepository.save(p);
    }

    @Transactional
    public Portfolio deleteCustomProject(Long portfolioId, Long projectId) {
        Portfolio p = portfolioRepository.findById(portfolioId)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + portfolioId));

        Project target = p.getProjects().stream()
                .filter(pr -> Objects.equals(pr.getId(), projectId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectId));

        if (!target.isCustomProject()) {
            throw new IllegalArgumentException("GitHub-synced projects cannot be deleted; hide them instead.");
        }
        p.getProjects().remove(target);
        return portfolioRepository.save(p);
    }

    @Transactional
    public Portfolio reorderProjects(Long portfolioId, List<Long> orderedProjectIds) {
        Portfolio p = portfolioRepository.findById(portfolioId)
                .orElseThrow(() -> new NoSuchElementException("Portfolio not found: " + portfolioId));

        Map<Long, Integer> orderMap = new HashMap<>();
        for (int i = 0; i < orderedProjectIds.size(); i++) {
            orderMap.put(orderedProjectIds.get(i), i);
        }

        int fallbackOrder = orderedProjectIds.size();
        for (Project proj : p.getProjects()) {
            Integer newOrder = orderMap.get(proj.getId());
            if (newOrder != null) {
                proj.setDisplayOrder(newOrder);
            } else {
                proj.setDisplayOrder(fallbackOrder++);
            }
            Set<String> edited = json.readStringSet(proj.getEditedFieldsJson());
            edited.add("displayOrder");
            proj.setEditedFieldsJson(json.toJson(edited));
        }
        return portfolioRepository.save(p);
    }

    private String generateUniqueSlug(String username) {
        String base = username.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]+", "-").replaceAll("^-|-$", "");
        if (base.isEmpty()) base = "developer";
        if (!portfolioRepository.existsBySlugIgnoreCase(base)) {
            return base;
        }
        int suffix = 2;
        while (portfolioRepository.existsBySlugIgnoreCase(base + "-" + suffix)) {
            suffix++;
        }
        return base + "-" + suffix;
    }
}
