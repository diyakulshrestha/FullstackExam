package com.portfolio.generator.controller;

import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.portfolio.generator.model.GitHubSnapshot;
import com.portfolio.generator.repository.GitHubSnapshotRepository;
import com.portfolio.generator.repository.PortfolioRepository;
import com.portfolio.generator.service.GitHubClientService;
import com.portfolio.generator.service.PortfolioMapper;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final PortfolioRepository portfolioRepository;
    private final GitHubSnapshotRepository snapshotRepository;
    private final CacheManager cacheManager;
    private final PortfolioMapper mapper;

    public AdminController(
            PortfolioRepository portfolioRepository,
            GitHubSnapshotRepository snapshotRepository,
            CacheManager cacheManager,
            PortfolioMapper mapper
    ) {
        this.portfolioRepository = portfolioRepository;
        this.snapshotRepository = snapshotRepository;
        this.cacheManager = cacheManager;
        this.mapper = mapper;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        var portfolios = portfolioRepository.findAllByOrderByUpdatedAtDesc().stream()
                .map(mapper::toResponse)
                .toList();

        var snapshots = snapshotRepository.findAll().stream()
                .sorted(Comparator.comparing(GitHubSnapshot::getFetchedAt).reversed())
                .limit(20)
                .map(s -> Map.<String, Object>of(
                        "id", s.getId(),
                        "username", s.getUsername(),
                        "repoCount", s.getRepoCount(),
                        "totalStars", s.getTotalStars(),
                        "source", s.getSource(),
                        "fetchedAt", s.getFetchedAt(),
                        "expiresAt", s.getExpiresAt()
                ))
                .toList();

        Map<String, Object> cacheInfo = new LinkedHashMap<>();
        Cache cache = cacheManager.getCache(GitHubClientService.CACHE_NAME);
        if (cache instanceof CaffeineCache cc) {
            var nativeCache = cc.getNativeCache();
            CacheStats stats = nativeCache.stats();
            cacheInfo.put("name", GitHubClientService.CACHE_NAME);
            cacheInfo.put("estimatedSize", nativeCache.estimatedSize());
            cacheInfo.put("hitCount", stats.hitCount());
            cacheInfo.put("missCount", stats.missCount());
            cacheInfo.put("hitRate", Math.round(stats.hitRate() * 10000.0) / 100.0);
        }

        return Map.of(
                "totalPortfolios", portfolios.size(),
                "publishedCount", portfolios.stream().filter(p -> p.published()).count(),
                "portfolios", portfolios,
                "snapshots", snapshots,
                "cache", cacheInfo
        );
    }

    @PostMapping("/cache/evict")
    public Map<String, Object> evictCache() {
        Cache cache = cacheManager.getCache(GitHubClientService.CACHE_NAME);
        if (cache != null) {
            cache.clear();
        }
        return Map.of("status", "EVICTED", "cacheName", GitHubClientService.CACHE_NAME);
    }
}
